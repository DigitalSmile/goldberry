package dev.goldberry.gradle.application.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;

import javax.xml.parsers.DocumentBuilderFactory;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

class WindowsInstallerTest {
    private static PackageMetadata metadata(String version, Path icon) {
        return new PackageMetadata("App & Company", "com.example.app", version, "Example", "windows-x64",
                "hello world.exe", icon);
    }

    @Test
    void checksMsiVersionAndPublicSigningSettings() {
        var app = metadata("1.2.0", null);
        var key = "a".repeat(40);
        assertThrows(GradleException.class, () -> new WindowsInstaller(metadata("1.2.65536", null), false, null, null));
        assertThrows(GradleException.class, () -> new WindowsInstaller(metadata("1.2.0-rc", null), false, null, null));
        assertThrows(GradleException.class, () -> new WindowsInstaller(app, true, "wrong", "https://example.org"));
        var failure = assertThrows(GradleException.class,
                () -> new WindowsInstaller(app, true, key, "https://example.org/?token=secret"));
        assertFalse(failure.getMessage().contains("secret"));
        assertThrows(GradleException.class, () -> new WindowsInstaller(app, true, key, "https://u:p@example.org/"));
        assertThrows(GradleException.class, () -> new WindowsInstaller(app, true, key, null));
    }

    @Test
    void preservesIdentityAndNestedFilesAndRejectsChangedPayload(@TempDir Path dir) throws Exception {
        var image = Files.createDirectory(dir.resolve("app & data"));
        var binary = Files.writeString(image.resolve("hello world.exe"), "app");
        var css = Files.writeString(Files.createDirectories(image.resolve("resources/menu")).resolve("app.css"), "theme");
        var first = new WindowsInstaller(metadata("1.2.0", null), false, null, null);
        var png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        var icon = Files.write(dir.resolve("app.ico"), ByteBuffer.allocate(22 + png.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x10000).putShort((short) 1).putInt(0x101).putInt(0x200001)
                .putInt(png.length).putInt(22).put(png).array());
        var update = new WindowsInstaller(metadata("1.3.0", icon), true, "a".repeat(40),
                "https://example.org/time");
        var xml = first.descriptor(first.payload(image), image);
        var next = update.descriptor(update.payload(image), image);
        assertTrue(next.contains("Icon=\"App.exe\""));
        assertTrue(xml.contains("Subdirectory=\"resources\\menu\""));
        assertTrue(xml.contains("Advertise=\"yes\""));
        assertTrue(xml.contains("EmbedCab=\"yes\""));
        var upgrade = upgradeCode(xml);
        assertEquals(upgrade, upgradeCode(next));
        Files.writeString(icon, "invalid");
        assertThrows(GradleException.class, () -> update.descriptor(update.payload(image), image));
        var extracted = Files.createDirectory(dir.resolve("extracted"));
        var files = Files.createDirectory(extracted.resolve("File"));
        Files.copy(binary, files.resolve("F0"));
        var copy = Files.copy(css, files.resolve("F1"));
        var decompiled = """
                <Wix><Package Name="App &amp; Company" Manufacturer="Example" Version="1.2.0" UpgradeCode="%s">
                  <StandardDirectory Id="ProgramFiles64Folder"><Directory Id="INSTALLFOLDER" Name="com.example.app">
                    <Component><File Id="F0" Name="hello world.exe"/>
                      <Shortcut Name="App &amp; Company" Directory="ProgramMenuFolder" Advertise="yes"/></Component>
                    <Directory Name="resources"><Directory Name="menu">
                      <Component><File Id="F1" Name="app.css"/></Component>
                    </Directory></Directory>
                  </Directory></StandardDirectory>
                </Package></Wix>
                """.formatted(upgrade);
        var check = Files.writeString(dir.resolve("check.wxs"), decompiled);
        first.verifyContents(image, check, extracted, null);
        Files.writeString(check, decompiled.replace("resources", "elsewhere"));
        assertThrows(IOException.class, () -> first.verifyContents(image, check, extracted, null));
        Files.writeString(check, decompiled);
        Files.writeString(copy, "changed");
        assertThrows(IOException.class, () -> first.verifyContents(image, check, extracted, null));
        Files.writeString(image.resolve("$(env.PATH).txt"), "value");
        assertThrows(IOException.class, () -> first.descriptor(first.payload(image), image));
    }

    private static String upgradeCode(String source) throws Exception {
        var builder = DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder();
        var document = builder.parse(new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)));
        return ((Element) document.getElementsByTagName("Package").item(0)).getAttribute("UpgradeCode");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void buildsAndInspectsAnUnsignedMsiWithWix(@TempDir Path dir) throws IOException {
        assumeTrue(Arrays.stream(System.getenv("PATH").split(";"))
                .anyMatch(path -> Files.exists(Path.of(path.replace("\"", ""), "wix.exe"))));
        var project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        var processes = project.getObjects().newInstance(DebianPackageTest.Services.class).getProcesses();
        var tools = new InstallerTools(processes, null);
        var image = Files.createDirectory(dir.resolve("staged app"));
        Files.copy(Path.of(System.getProperty("java.home"), "bin", "java.exe"), image.resolve("hello world.exe"));
        Files.writeString(Files.createDirectories(image.resolve("resources/menu")).resolve("app.css"), "theme");
        var installer = new WindowsInstaller(metadata("1.2.0", null), false, null, null);
        var output = dir.resolve("hello.msi");
        installer.build(image, output, Files.createDirectory(dir.resolve("build")), tools);
        installer.verify(image, output, Files.createDirectory(dir.resolve("verify")), tools);
    }
}
