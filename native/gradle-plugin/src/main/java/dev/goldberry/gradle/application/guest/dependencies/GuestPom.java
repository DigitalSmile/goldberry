package dev.goldberry.gradle.application.guest.dependencies;

import java.util.LinkedHashMap;
import java.util.Map;

import org.gradle.api.GradleException;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.artifacts.result.ResolvedVariantResult;
import org.gradle.api.attributes.Category;

/// Projects selected Gradle variants onto Maven compile and runtime scopes.
/// Explicit resolved versions avoid copying parent POMs and Gradle's private metadata cache.
final class GuestPom {
    private final ModuleComponentIdentifier id;
    private final Map<ModuleComponentIdentifier, String> dependencies = new LinkedHashMap<>();
    private final Map<ModuleComponentIdentifier, String> management = new LinkedHashMap<>();
    private boolean platform;

    GuestPom(ModuleComponentIdentifier id) {
        this.id = id;
    }

    static String directory(ModuleComponentIdentifier id) {
        if (!id.getGroup().matches("[\\w.-]+") || !id.getModule().matches("[\\w.-]+")
                || !id.getVersion().matches("[\\w.+-]+")) {
            throw new GradleException("Unsupported guest Maven coordinate: " + id);
        }
        return id.getGroup().replace('.', '/') + "/" + id.getModule() + "/" + id.getVersion() + "/";
    }

    static String path(ModuleComponentIdentifier id) {
        return directory(id) + id.getModule() + "-" + id.getVersion() + ".pom";
    }

    void variant(ResolvedVariantResult variant) {
        platform |= platform(variant);
    }

    private static boolean platform(ResolvedVariantResult variant) {
        var category = variant.getAttributes().getAttribute(Category.CATEGORY_ATTRIBUTE);
        return category != null && (category.getName().equals(Category.REGULAR_PLATFORM)
                || category.getName().equals(Category.ENFORCED_PLATFORM));
    }

    void add(ResolvedDependencyResult dependency, boolean compile) {
        if (dependency.getSelected().getId() instanceof ModuleComponentIdentifier target) {
            if (dependency.isConstraint()) {
                management.putIfAbsent(target, "");
            } else if (platform(dependency.getResolvedVariant())) {
                management.put(target, "<type>pom</type><scope>import</scope>");
            } else {
                // Compile classpaths are collected first. A runtime edge must not demote an API dependency.
                dependencies.putIfAbsent(target, compile ? "" : "<scope>runtime</scope>");
            }
        }
    }

    String xml() {
        var xml = new StringBuilder("<project><modelVersion>4.0.0</modelVersion>");
        coordinates(xml, id);
        if (platform) {
            xml.append("<packaging>pom</packaging>");
        }
        if (!management.isEmpty()) {
            xml.append("<dependencyManagement>");
            append(xml, management);
            xml.append("</dependencyManagement>");
        }
        append(xml, dependencies);
        return xml.append("</project>\n").toString();
    }

    private static void append(StringBuilder xml, Map<ModuleComponentIdentifier, String> entries) {
        xml.append("<dependencies>");
        entries.forEach((target, scope) -> {
            xml.append("<dependency>");
            coordinates(xml, target);
            xml.append(scope).append("</dependency>");
        });
        xml.append("</dependencies>");
    }

    private static void coordinates(StringBuilder xml, ModuleComponentIdentifier id) {
        xml.append("<groupId>").append(id.getGroup()).append("</groupId>")
                .append("<artifactId>").append(id.getModule()).append("</artifactId>")
                .append("<version>").append(id.getVersion()).append("</version>");
    }
}
