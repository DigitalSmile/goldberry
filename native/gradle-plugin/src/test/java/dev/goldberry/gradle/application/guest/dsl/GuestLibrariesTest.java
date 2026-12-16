package dev.goldberry.gradle.application.guest.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

import dev.goldberry.gradle.application.guest.library.NativeSource;
import dev.goldberry.gradle.application.guest.library.NativeVariant;
import dev.goldberry.gradle.application.guest.model.GuestTarget;

class GuestLibrariesTest {
    @Test
    void readsLateEntriesOnlyForApplicableVariantsAndKeepsProjectRelativePaths() {
        var project = ProjectBuilder.builder().build();
        var root = project.getLayout().getProjectDirectory();
        var libraries = project.getObjects().newInstance(GuestLibraries.class);
        var plan = libraries.plan(GuestTarget.LINUX_X64, root);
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
            library.onlyOn("macos-arm64");
            library.variants(variants -> variants.linuxX64(ignored -> {}));
        });
        entry.set("libcodec.so");
        assertEquals(Map.of("codec", new NativeVariant(new NativeSource.Local("native/codec"), "libcodec.so")),
                plan.get().libraries());
    }

    @Test
    void preservesPendingSelectionsWithoutRepositoriesOrProducerProjects() {
        var project = ProjectBuilder.builder().build();
        var libraries = project.getObjects().newInstance(GuestLibraries.class);
        libraries.runtime("codec", library -> library.variants(variants -> {
            variants.linuxArm64(variant -> {
                variant.fromGuestTask(":codec:installNative", selection -> {
                    selection.include("lib/**");
                    selection.stripPrefix("lib/");
                });
                variant.getEntryFile().set("libcodec.so");
            });
            variants.macosArm64(variant -> {
                variant.fromModule("org.example:codec:1:macos-arm64@zip");
                variant.getEntryFile().set("libcodec.dylib");
            });
        }));
        var root = project.getLayout().getProjectDirectory();
        var linux = libraries.plan(GuestTarget.LINUX_ARM64, root).get();
        var mac = libraries.plan(GuestTarget.MACOS_ARM64, root).get();
        assertEquals(new NativeSource.GuestTask(":codec:installNative", List.of("lib/**"), "lib"),
                linux.libraries().get("codec").source());
        assertEquals(new NativeSource.Module("org.example:codec:1:macos-arm64@zip", List.of(), ""),
                mac.libraries().get("codec").source());
    }

    @Test
    void rejectsAmbiguousSourcesAndFilesOutsideTheDeclaringProject() {
        var project = ProjectBuilder.builder().build();
        var root = project.getLayout().getProjectDirectory();
        var libraries = project.getObjects().newInstance(GuestLibraries.class);
        libraries.runtime("codec", library -> library.variants(variants -> {
            variants.linuxX64(variant -> {
                variant.from("native/codec");
                variant.fromGuestTask(":codec:build");
            });
            variants.windowsX64(variant -> {
                variant.from(root.file("../codec.dll"));
                variant.getEntryFile().set("codec.dll");
            });
            assertThrows(GradleException.class, () -> variants.windowsX64(ignored -> {}));
        }));
        assertThrows(GradleException.class, () -> libraries.runtime("codec", ignored -> {}));
        var linux = libraries.plan(GuestTarget.LINUX_X64, root);
        var windows = libraries.plan(GuestTarget.WINDOWS_X64, root);
        assertTrue(assertThrows(GradleException.class, linux::get).getMessage().contains("exactly one source"));
        assertTrue(assertThrows(GradleException.class, windows::get).getMessage().contains("declaring project"));
    }
}
