package dev.goldberry.gradle.application.packaging;

import static dev.goldberry.gradle.application.packaging.InstallerTools.run;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.gradle.api.GradleException;
import org.gradle.process.ExecOperations;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import dev.goldberry.gradle.application.archive.ArchiveFiles;
import dev.goldberry.gradle.application.progress.BuildProgress;

/// A per-machine WiX 4 installer with an upgrade identity independent of the application version.
record WindowsInstaller(PackageMetadata metadata, boolean signing, String signingKey, String timestampUrl)
        implements NativeInstaller {
    WindowsInstaller {
        var version = metadata.version().split("\\.", -1);
        if (!metadata.version().matches("[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,5}")
                || Integer.parseInt(version[0]) > 255 || Integer.parseInt(version[1]) > 255
                || Integer.parseInt(version[2]) > 65535) {
            throw new GradleException("Set goldberry.packaging.version to an MSI version up to 255.255.65535.");
        }
        if (!metadata.executable().toLowerCase(Locale.ROOT).endsWith(".exe")
                || metadata.icon() != null && !metadata.icon().toString().toLowerCase(Locale.ROOT).endsWith(".ico")) {
            throw new GradleException("Windows packaging requires an .exe and accepts an optional .ico icon.");
        }
        if (signing && (signingKey == null || !signingKey.matches("[0-9a-fA-F]{40}") || !validTimestamp(timestampUrl))) {
            throw new GradleException("Set goldberry.packaging.windows.signingKey to the certificate thumbprint "
                    + "and timestampUrl to a public RFC 3161 endpoint without credentials or query parameters.");
        }
    }

    private static boolean validTimestamp(String value) {
        try {
            var uri = new URI(value == null ? "" : value);
            return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null;
        } catch (URISyntaxException invalid) {
            return false;
        }
    }

    @Override
    public void build(Path distribution, Path output, Path work, ExecOperations processes, BuildProgress progress)
            throws IOException {
        var image = work.resolve("image");
        ArchiveFiles.copyTree(distribution, image);
        var files = payload(image);
        var source = Files.writeString(work.resolve("package.wxs"), descriptor(files, image));
        if (signing) {
            NativeInstaller.step(progress, BuildProgress.Step.SIGN_WINDOWS, () -> {
                for (var relative : files.values()) {
                    if (code(relative)) {
                        sign(image.resolve(relative), processes);
                    }
                }
            });
        }
        run(processes, "wix", "build", "-arch", "x64", "-pdbtype", "none", "-o", output, source);
        if (signing) {
            NativeInstaller.step(progress, BuildProgress.Step.SIGN_MSI, () -> sign(output, processes));
        }
    }

    private void sign(Path file, ExecOperations processes) throws IOException {
        run(processes, "signtool", "sign", "/sha1", signingKey, "/fd", "SHA256",
                "/tr", timestampUrl, "/td", "SHA256", file);
        verifySignature(file, processes);
    }

    private void verifySignature(Path file, ExecOperations processes) throws IOException {
        run(processes, "signtool", "verify", "/pa", "/all", "/tw", file);
        run(processes, Map.of("GB_SIGNED_FILE", file.toAbsolutePath().toString(), "GB_SIGNER", signingKey),
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command", """
                        $ErrorActionPreference = 'Stop'
                        $signature = Get-AuthenticodeSignature -LiteralPath $env:GB_SIGNED_FILE
                        if ($signature.SignerCertificate.Thumbprint -ne $env:GB_SIGNER) { exit 1 }
                        """);
    }

    private static boolean code(Path name) {
        var lower = name.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".exe") || lower.endsWith(".dll");
    }

    Map<String, Path> payload(Path root) throws IOException {
        ArchiveFiles.checkSegment(metadata.identifier());
        ArchiveFiles.checkSegment(metadata.name());
        var files = new LinkedHashMap<String, Path>();
        try (var tree = Files.walk(root)) {
            for (var file : tree.sorted().toList()) {
                if (Files.isDirectory(file, NOFOLLOW_LINKS)) {
                    continue;
                }
                if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    throw new IOException("MSI payload must contain regular files.");
                }
                var relative = root.relativize(file);
                for (var segment : relative) {
                    ArchiveFiles.checkSegment(segment.toString());
                }
                // Signing changes PE bytes. Bind the original digest into the signed MSI file table.
                var id = "F" + files.size() + (signing && code(relative) ? "_" + ArchiveFiles.sha256(file) : "");
                files.put(id, relative);
            }
        }
        if (!files.containsValue(Path.of(metadata.executable()))) {
            throw new IOException("Missing Windows executable in the distribution.");
        }
        return files;
    }

    private String upgradeCode() {
        return "{" + UUID.nameUUIDFromBytes(metadata.identifier().getBytes(StandardCharsets.UTF_8)) + "}";
    }

    private static String xml(String value) throws IOException {
        if (value.contains("$(") || value.contains("!(")) {
            throw new IOException("WiX variable expressions are not allowed in package metadata or paths.");
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    String descriptor(Map<String, Path> files, Path root) throws IOException {
        var name = xml(metadata.name());
        if (metadata.icon() != null) {
            try (var input = new DataInputStream(Files.newInputStream(metadata.icon()))) {
                if (Files.size(metadata.icon()) < 22 || input.readInt() != 0x100 || input.readShort() == 0) {
                    throw new GradleException("Set goldberry.packaging.icon to an ICO file containing an image.");
                }
            }
        }
        var icon = metadata.icon() == null ? "" : """
                <Icon Id="App.exe" SourceFile="%s"/>
                <Property Id="ARPPRODUCTICON" Value="App.exe"/>
                """.formatted(xml(metadata.icon().toAbsolutePath().toString()));
        var source = new StringBuilder("""
                <Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">
                  <Package Name="%s" Manufacturer="%s" Version="%s" UpgradeCode="%s" Scope="perMachine">
                    <MajorUpgrade DowngradeErrorMessage="A newer version is already installed."/>
                    <MediaTemplate EmbedCab="yes"/>
                    %s
                    <StandardDirectory Id="ProgramFiles64Folder">
                      <Directory Id="INSTALLFOLDER" Name="%s"/>
                    </StandardDirectory>
                    <Feature Id="Main" Level="1">
                """.formatted(name, xml(metadata.vendor()), metadata.version(), upgradeCode(), icon, metadata.identifier()));
        for (var entry : files.entrySet()) {
            var relative = entry.getValue();
            var folder = relative.getParent() == null ? "" :
                    " Subdirectory=\"" + xml(relative.getParent().toString().replace('/', '\\')) + "\"";
            var shortcut = !relative.equals(Path.of(metadata.executable())) ? "" : """
                    <Shortcut Id="Launch" Directory="ProgramMenuFolder" Name="%s" WorkingDirectory="INSTALLFOLDER"
                              Advertise="yes"%s/>
                    """.formatted(name, metadata.icon() == null ? "" : " Icon=\"App.exe\"");
            source.append("""
                    <Component Directory="INSTALLFOLDER" Guid="*"%s>
                      <File Id="%s" Source="%s" KeyPath="yes">%s</File>
                    </Component>
                    """.formatted(folder, entry.getKey(), xml(root.resolve(relative).toAbsolutePath().toString()), shortcut));
        }
        return source.append("</Feature></Package></Wix>\n").toString();
    }

    @Override
    public void verify(Path distribution, Path output, Path work, ExecOperations processes) throws IOException {
        if (signing) {
            verifySignature(output, processes);
        }
        var source = work.resolve("check.wxs");
        var extracted = work.resolve("extracted");
        run(processes, "wix", "msi", "decompile", "-x", extracted, "-o", source, output);
        verifyContents(distribution, source, extracted, processes);
    }

    void verifyContents(Path distribution, Path source, Path extracted, ExecOperations processes) throws IOException {
        var files = payload(distribution);
        inspect(source, new LinkedHashMap<>(files));
        for (var entry : files.entrySet()) {
            var file = extracted.resolve("File").resolve(entry.getKey());
            var relative = entry.getValue();
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                throw new IOException("Missing MSI payload for " + relative);
            }
            if (signing && code(relative)) {
                var extension = relative.toString().toLowerCase(Locale.ROOT).endsWith(".exe") ? ".exe" : ".dll";
                verifySignature(Files.move(file, file.resolveSibling(entry.getKey() + extension)), processes);
            } else if (Files.mismatch(file, distribution.resolve(relative)) != -1) {
                throw new IOException("MSI payload differs from the staged " + relative);
            }
        }
    }

    private void inspect(Path source, Map<String, Path> expected) throws IOException {
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var document = factory.newDocumentBuilder().parse(source.toFile());
            var product = (Element) document.getElementsByTagName("Package").item(0);
            var shortcuts = document.getElementsByTagName("Shortcut");
            var shortcut = (Element) shortcuts.item(0);
            var files = document.getElementsByTagName("File");
            if (product == null || !metadata.name().equals(product.getAttribute("Name"))
                    || !metadata.vendor().equals(product.getAttribute("Manufacturer"))
                    || !metadata.version().equals(product.getAttribute("Version"))
                    || !upgradeCode().equalsIgnoreCase(product.getAttribute("UpgradeCode"))
                    || shortcuts.getLength() != 1 || !metadata.name().equals(shortcut.getAttribute("Name"))
                    || !"yes".equals(shortcut.getAttribute("Advertise")) || shortcut.hasAttribute("Arguments")
                    || !"ProgramMenuFolder".equals(shortcut.getAttribute("Directory"))
                    || document.getElementsByTagName("CustomAction").getLength() != 0
                    || files.getLength() != expected.size()) {
                throw new IOException("Unexpected MSI metadata, shortcut, custom action or file count.");
            }
            for (int i = 0; i < files.getLength(); i++) {
                var file = (Element) files.item(i);
                var relative = expected.remove(file.getAttribute("Id"));
                var directory = file.getParentNode().getParentNode();
                if (relative == null || !relative.getFileName().toString().equals(file.getAttribute("Name"))
                        || relative.equals(Path.of(metadata.executable())) && shortcut.getParentNode() != file.getParentNode()) {
                    throw new IOException("Unexpected MSI file.");
                }
                for (var parent = relative.getParent(); parent != null; parent = parent.getParent()) {
                    if (!(directory instanceof Element dir) || !parent.getFileName().toString().equals(dir.getAttribute("Name"))) {
                        throw new IOException("Incorrect MSI directory for " + relative);
                    }
                    directory = directory.getParentNode();
                }
                if (!(directory instanceof Element root) || !metadata.identifier().equals(root.getAttribute("Name"))
                        || !(root.getParentNode() instanceof Element programFiles)
                        || !"ProgramFiles64Folder".equals(programFiles.getAttribute("Id"))) {
                    throw new IOException("Unexpected MSI installation directory.");
                }
            }
        } catch (ParserConfigurationException | SAXException invalid) {
            throw new IOException("Cannot read the decompiled WiX package.", invalid);
        }
    }
}
