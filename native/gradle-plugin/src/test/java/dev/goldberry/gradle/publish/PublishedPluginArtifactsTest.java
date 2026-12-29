package dev.goldberry.gradle.publish;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import groovy.json.JsonSlurper;
import org.gradle.api.JavaVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

@EnabledIfSystemProperty(named = "goldberry.consumer.repository", matches = ".+")
class PublishedPluginArtifactsTest {

    private static final String GROUP = "dev.goldberry";
    private static final String ARTIFACT = "goldberry-gradle-plugin";
    private static final String APPLICATION = "dev.goldberry.application";
    private static final String APPLICATION_CLASS = "dev.goldberry.gradle.application.GoldberryApplicationPlugin";
    private static final String WEAVER = "dev.goldberry.weaver.WeaverMain";
    private static final String REMOVED_PLUGIN = "dev.goldberry.weave";
    private static final String PORTAL_REPOSITORY = "goldberry.consumer.portalRepository";

    @Test
    void markerPointsToTheVersionedImplementationAndItsDocumentation()
            throws IOException, ParserConfigurationException, SAXException, XPathExpressionException {
        assertPublication(Path.of(System.getProperty("goldberry.consumer.repository")));
    }

    @Test
    @EnabledIfSystemProperty(named = PORTAL_REPOSITORY, matches = ".+")
    void portalPublishesOnlyTheApplicationMarkerWithTheSameJava25Plugin()
            throws IOException, ParserConfigurationException, SAXException, XPathExpressionException {
        var central = Path.of(System.getProperty("goldberry.consumer.repository"));
        var portal = Path.of(System.getProperty(PORTAL_REPOSITORY));
        var version = System.getProperty("goldberry.consumer.version");
        assertFalse(Files.isSameFile(central, portal), "Stage the Portal in a separate repository");
        assertPublication(portal);

        for (var suffix : List.of(".jar", "-sources.jar", "-javadoc.jar")) {
            var expected = artifact(central, GROUP, ARTIFACT, version, suffix);
            var actual = artifact(portal, GROUP, ARTIFACT, version, suffix);
            assertEquals(-1, Files.mismatch(expected, actual), actual::toString);
        }
    }

    private static void assertPluginRequirements(Path repository, String version) {
        var metadata = (Map<?, ?>) new JsonSlurper().parse(
                artifact(repository, GROUP, ARTIFACT, version, ".module").toFile());
        var variants = (List<?>) metadata.get("variants");
        for (var name : List.of("apiElements", "runtimeElements")) {
            var variant = variants.stream().map(item -> (Map<?, ?>) item)
                    .filter(item -> name.equals(item.get("name"))).findFirst().orElseThrow();
            var attributes = (Map<?, ?>) variant.get("attributes");
            assertEquals(25, attributes.get("org.gradle.jvm.version"), name);
            assertEquals("9.1.0", attributes.get("org.gradle.plugin.api-version"), name);
        }
    }

    private static void assertPublication(Path repository)
            throws IOException, ParserConfigurationException, SAXException, XPathExpressionException {
        var version = System.getProperty("goldberry.consumer.version");
        var removed = artifact(repository, REMOVED_PLUGIN, REMOVED_PLUGIN + ".gradle.plugin", version, ".pom");
        assertFalse(Files.exists(removed), () -> "Unexpected standalone marker at " + removed);
        var marker = APPLICATION + ".gradle.plugin";
        var markerPom = artifact(repository, APPLICATION, marker, version, ".pom");
        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var parser = factory.newDocumentBuilder();
        var pom = parser.parse(markerPom.toFile());
        var xpath = XPathFactory.newDefaultInstance().newXPath();

        assertCoordinates(xpath, pom, "/project", APPLICATION, marker, version);
        assertEquals("pom", xpath.evaluate("/project/packaging", pom));
        assertEquals("1", xpath.evaluate("count(/project/dependencies/dependency)", pom));
        assertCoordinates(xpath, pom, "/project/dependencies/dependency", GROUP, ARTIFACT, version);
        var implementationPom = parser.parse(artifact(repository, GROUP, ARTIFACT, version, ".pom").toFile());
        assertCoordinates(xpath, implementationPom, "/project", GROUP, ARTIFACT, version);
        assertEquals("0", xpath.evaluate("count(/project/dependencies/dependency[artifactId='goldberry-weaver'])",
                implementationPom));
        assertPluginRequirements(repository, version);

        try (var jar = new JarFile(artifact(repository, GROUP, ARTIFACT, version, ".jar").toFile())) {
            assertNull(jar.getEntry("META-INF/gradle-plugins/" + REMOVED_PLUGIN + ".properties"));
            var descriptor = jar.getEntry("META-INF/gradle-plugins/" + APPLICATION + ".properties");
            assertNotNull(descriptor, "Missing descriptor for " + APPLICATION);
            var properties = new Properties();
            try (var entry = jar.getInputStream(descriptor)) {
                properties.load(entry);
            }
            assertEquals(APPLICATION_CLASS, properties.getProperty("implementation-class"));
            assertEquals("DECLARED_SUPPORTED", properties.getProperty("compatibility.feature.configuration-cache"));
            assertEquals(WEAVER, jar.getManifest().getMainAttributes().getValue(Attributes.Name.MAIN_CLASS));
            for (var entryPoint : List.of(APPLICATION_CLASS, WEAVER)) {
                var classPath = entryPoint.replace('.', '/');
                assertNotNull(jar.getEntry(classPath + ".class"), entryPoint);
                assertContains(artifact(repository, GROUP, ARTIFACT, version, "-sources.jar"), classPath + ".java");
                assertContains(artifact(repository, GROUP, ARTIFACT, version, "-javadoc.jar"), classPath + ".html");
            }
            for (var type : jar.stream().filter(entry -> entry.getName().endsWith(".class")).toList()) {
                try (var bytes = jar.getInputStream(type)) {
                    assertEquals(JavaVersion.VERSION_25, JavaVersion.forClass(bytes.readNBytes(8)), type::getName);
                }
            }
            var packagedVersion = jar.getEntry("dev/goldberry/gradle/version.txt");
            assertNotNull(packagedVersion, "Missing packaged Goldberry version");
            try (var entry = jar.getInputStream(packagedVersion)) {
                assertEquals(version, new String(entry.readAllBytes(), UTF_8).trim());
            }
        }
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
