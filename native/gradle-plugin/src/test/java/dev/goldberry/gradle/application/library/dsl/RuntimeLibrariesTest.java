package dev.goldberry.gradle.application.library.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.goldberry.gradle.application.HostTarget;
import dev.goldberry.gradle.application.library.NativeSource;
import dev.goldberry.gradle.application.library.NativeVariant;

class RuntimeLibrariesTest {
    @ParameterizedTest
    @ValueSource(strings = {"linux-arm64", "linux-aarch64"})
    void acceptsBothDescriptorAndClassifierNames(String target) {
        var project = ProjectBuilder.builder().build();
        var libraries = project.getObjects().newInstance(RuntimeLibraries.class);
        libraries.runtime("codec", library -> {
            library.onlyOn(target);
            library.variants(variants -> variants.linuxArm64(variant -> {
                variant.from("codec.so");
                variant.getEntryFile().set("codec.so");
            }));
        });
        var root = project.getLayout().getProjectDirectory();
        assertTrue(libraries.plan(HostTarget.LINUX_AARCH64, root).get().libraries().containsKey("codec"));
        assertTrue(libraries.plan(HostTarget.LINUX_X64, root).get().libraries().isEmpty());
    }

    @Test
    void readsLateEntriesOnlyForApplicableVariantsAndKeepsProjectRelativePaths() {
        var project = ProjectBuilder.builder().build();
        var root = project.getLayout().getProjectDirectory();
        var libraries = project.getObjects().newInstance(RuntimeLibraries.class);
        var plan = libraries.plan(HostTarget.LINUX_X64, root);
        var entry = project.getObjects().property(String.class);
        libraries.runtime("codec", library -> library.variants(variants -> {
            variants.linuxX64(variant -> {
                variant.from(root.dir("native/codec"));
                variant.getEntryFile().set(entry);
            });
            variants.windowsX64(variant -> variant.getEntryFile().set(project.getProviders().provider(() -> {
                throw new AssertionError("Queried the Windows entry on Linux");
            })));
        }));
        libraries.runtime("extra", library -> {
            library.onlyOn("macos-aarch64");
            library.variants(variants -> variants.linuxX64(ignored -> {}));
        });
        entry.set("libcodec.so");
        assertEquals(Map.of("codec", new NativeVariant(new NativeSource.Local("native/codec"), "libcodec.so")),
                plan.get().libraries());
    }

    @Test
    void preservesPendingSelectionsWithoutRepositories() {
        var project = ProjectBuilder.builder().build();
        var libraries = project.getObjects().newInstance(RuntimeLibraries.class);
        libraries.runtime("codec", library -> library.variants(variants -> {
            variants.linuxArm64(variant -> {
                variant.fromModule("org.example:codec:1:linux-aarch64@zip", selection -> {
                    selection.include("lib/**");
                    selection.stripPrefix("lib/");
                });
                variant.getEntryFile().set("libcodec.so");
            });
            variants.macosArm64(variant -> {
                variant.fromModule("org.example:codec:1:macos-aarch64@zip");
                variant.getEntryFile().set("libcodec.dylib");
            });
        }));
        var root = project.getLayout().getProjectDirectory();
        var linux = libraries.plan(HostTarget.LINUX_AARCH64, root).get();
        var mac = libraries.plan(HostTarget.MACOS_AARCH64, root).get();
        assertEquals(new NativeSource.Module("org.example:codec:1:linux-aarch64@zip", List.of("lib/**"), "lib"),
                linux.libraries().get("codec").source());
        assertEquals(new NativeSource.Module("org.example:codec:1:macos-aarch64@zip", List.of(), ""),
                mac.libraries().get("codec").source());
    }

    @Test
    void rejectsAmbiguousSourcesAndFilesOutsideTheDeclaringProject() {
        var project = ProjectBuilder.builder().build();
        var root = project.getLayout().getProjectDirectory();
        var libraries = project.getObjects().newInstance(RuntimeLibraries.class);
        libraries.runtime("codec", library -> library.variants(variants -> {
            variants.linuxX64(variant -> {
                variant.from("native/codec");
                variant.fromModule("org.example:codec:1:linux-x64");
            });
            variants.windowsX64(variant -> {
                variant.from(root.file("../codec.dll"));
                variant.getEntryFile().set("codec.dll");
            });
            assertThrows(GradleException.class, () -> variants.windowsX64(ignored -> {}));
        }));
        assertThrows(GradleException.class, () -> libraries.runtime("codec", ignored -> {}));
        var linux = libraries.plan(HostTarget.LINUX_X64, root);
        var windows = libraries.plan(HostTarget.WINDOWS_X64, root);
        assertTrue(assertThrows(GradleException.class, linux::get).getMessage().contains("exactly one source"));
        assertTrue(assertThrows(GradleException.class, windows::get).getMessage().contains("declaring project"));
    }
}
