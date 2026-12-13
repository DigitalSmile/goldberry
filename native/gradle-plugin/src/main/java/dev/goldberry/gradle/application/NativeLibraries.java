package dev.goldberry.gradle.application;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.gradle.api.GradleException;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.artifacts.result.UnresolvedDependencyResult;

/// Native libraries and JVM access needed by the selected Java runtime modules.
record NativeLibraries(Set<OptionalLibrary> optionalLibraries) {

    private static final String GROUP = "dev.goldberry";
    private static final String CORE_ARTIFACT = "goldberry-natives";
    private static final String NATIVE_ACCESS = "--enable-native-access=dev.goldberry.";

    private enum OptionalLibrary {
        MEDIA("media", true),
        VECTOR("vector", true),
        HTML("html", false);

        private final String name;
        private final boolean automaticClassifier;

        OptionalLibrary(String name, boolean automaticClassifier) {
            this.name = name;
            this.automaticClassifier = automaticClassifier;
        }
    }

    static NativeLibraries from(ResolvedComponentResult root) {
        return from(root, false);
    }

    static List<String> archiveModules(ResolvedComponentResult root, boolean liteHtml) {
        var modules = new ArrayList<String>();
        modules.add("core");
        for (var library : from(root, true).optionalLibraries) {
            if (library.automaticClassifier || liteHtml) {
                modules.add(library.name);
            }
        }
        return List.copyOf(modules);
    }

    private static NativeLibraries from(ResolvedComponentResult root, boolean requireComplete) {
        var optional = EnumSet.noneOf(OptionalLibrary.class);
        var visited = new HashSet<ComponentIdentifier>();
        var pending = new ArrayDeque<ResolvedComponentResult>();
        pending.add(root);
        while (!pending.isEmpty()) {
            var component = pending.remove();
            if (!visited.add(component.getId())) {
                continue;
            }
            var module = component.getModuleVersion();
            if (module != null && module.getGroup().equals(GROUP)) {
                for (var library : OptionalLibrary.values()) {
                    if (module.getName().equals("goldberry-" + library.name)) {
                        optional.add(library);
                    }
                }
            }
            for (var dependency : component.getDependencies()) {
                if (dependency instanceof ResolvedDependencyResult resolved && !resolved.isConstraint()) {
                    pending.add(resolved.getSelected());
                } else if (requireComplete && dependency instanceof UnresolvedDependencyResult unresolved) {
                    throw new GradleException("Cannot select native libraries from an incomplete runtime classpath.",
                            unresolved.getFailure());
                }
            }
        }
        return new NativeLibraries(optional);
    }

    List<String> coordinates(List<HostTarget> targets, String version) {
        var coordinates = new ArrayList<String>();
        for (var target : targets) {
            coordinates.add(GROUP + ":" + CORE_ARTIFACT + ":" + version + ":" + target.classifier());
            for (var library : optionalLibraries) {
                if (library.automaticClassifier) {
                    coordinates.add(GROUP + ":goldberry-" + library.name + ":" + version + ":natives-" + target.classifier());
                }
            }
        }
        return List.copyOf(coordinates);
    }

    List<String> nativeAccessArguments() {
        var arguments = new ArrayList<String>();
        arguments.add(NATIVE_ACCESS + "natives");
        for (var library : optionalLibraries) {
            arguments.add(NATIVE_ACCESS + library.name);
        }
        return List.copyOf(arguments);
    }
}
