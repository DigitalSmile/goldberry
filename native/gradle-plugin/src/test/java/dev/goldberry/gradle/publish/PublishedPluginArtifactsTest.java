package dev.goldberry.gradle.publish;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
import java.util.zip.ZipFile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@EnabledIfSystemProperty(named = "goldberry.consumer.repository", matches = ".+")
class PublishedPluginArtifactsTest {

    private static final String GROUP = "dev.goldberry";
    private static final String ARTIFACT = "goldberry-gradle-plugin";

    @ParameterizedTest
    @CsvSource({
        "dev.goldberry.application, dev.goldberry.gradle.application.GoldberryApplicationPlugin",
        "dev.goldberry.weave, dev.goldberry.gradle.weave.WeavePlugin"
    })
    void markerPointsToTheVersionedImplementationAndItsDocumentation(String pluginId, String implementationClass)
            throws IOException, ParserConfigurationException, SAXException, XPathExpressionException {
        var repository = Path.of(System.getProperty("goldberry.consumer.repository"));
        var version = System.getProperty("goldberry.consumer.version");
        var marker = pluginId + ".gradle.plugin";
        var markerPom = artifact(repository, pluginId, marker, version, ".pom");
        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var pom = factory.newDocumentBuilder().parse(markerPom.toFile());
        var xpath = XPathFactory.newDefaultInstance().newXPath();

        assertCoordinates(xpath, pom, "/project", pluginId, marker, version);
        assertEquals("pom", xpath.evaluate("/project/packaging", pom));
        assertEquals("1", xpath.evaluate("count(/project/dependencies/dependency)", pom));
        assertCoordinates(xpath, pom, "/project/dependencies/dependency", GROUP, ARTIFACT, version);

        var classPath = implementationClass.replace('.', '/');
        try (var jar = new ZipFile(artifact(repository, GROUP, ARTIFACT, version, ".jar").toFile())) {
            var descriptor = jar.getEntry("META-INF/gradle-plugins/" + pluginId + ".properties");
            assertNotNull(descriptor, "Missing descriptor for " + pluginId);
            var properties = new Properties();
            try (var entry = jar.getInputStream(descriptor)) {
                properties.load(entry);
            }
            assertEquals(implementationClass, properties.getProperty("implementation-class"));
            assertNotNull(jar.getEntry(classPath + ".class"), implementationClass);
            var packagedVersion = jar.getEntry("dev/goldberry/gradle/version.txt");
            assertNotNull(packagedVersion, "Missing packaged Goldberry version");
            try (var entry = jar.getInputStream(packagedVersion)) {
                assertEquals(version, new String(entry.readAllBytes(), UTF_8).trim());
            }
        }
        assertContains(artifact(repository, GROUP, ARTIFACT, version, "-sources.jar"), classPath + ".java");
        assertContains(artifact(repository, GROUP, ARTIFACT, version, "-javadoc.jar"), classPath + ".html");
    }

    private static Path artifact(Path repository, String group, String name, String version, String suffix) {
        return repository.resolve(group.replace('.', '/')).resolve(name).resolve(version)
                .resolve(name + "-" + version + suffix);
    }

    private static void assertCoordinates(XPath xpath, Document pom, String parent, String group, String name,
            String version) throws XPathExpressionException {
        assertEquals(group, xpath.evaluate(parent + "/groupId", pom));
        assertEquals(name, xpath.evaluate(parent + "/artifactId", pom));
        assertEquals(version, xpath.evaluate(parent + "/version", pom));
    }

    private static void assertContains(Path archive, String entry) throws IOException {
        try (var jar = new ZipFile(archive.toFile())) {
            assertNotNull(jar.getEntry(entry), () -> "Missing " + entry + " in " + archive.getFileName());
        }
    }
}
