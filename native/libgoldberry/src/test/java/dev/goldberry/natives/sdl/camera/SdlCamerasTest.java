package dev.goldberry.natives.sdl.camera;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.NativeLibraryRequirement;
import dev.goldberry.natives.layout.Layouts;
import dev.goldberry.natives.sdl.Sdl;
import dev.goldberry.natives.sdl.SdlException;
import dev.goldberry.natives.sdl.SdlSubsystem;
import dev.goldberry.natives.sdl.camera.format.SdlCameraPixelFormat;
import dev.goldberry.natives.sdl.camera.format.SdlCameraSpec;
import dev.goldberry.natives.sdl.media.calls.SdlCameraCalls;

/// The camera list against SDL's `dummy` camera driver, which lists none: what
/// CI and a machine without a camera see. A real camera is a hand check.
@DisplayName("SdlCameras, on SDL's dummy camera driver")
class SdlCamerasTest {

    /// Whether [#dummyDriver] got as far as setting the hint. A skipped set-up
    /// has nothing to undo, and without the library `Sdl.get()` throws.
    private boolean hinted;

    @BeforeEach
    void dummyDriver() {
        NativeLibraryRequirement.enforce();
        assumeFalse(Sdl.get().wasInit().contains(SdlSubsystem.CAMERA), "something else holds the camera subsystem");
        Sdl.get().setHint(Sdl.CAMERA_DRIVER_HINT, "dummy");
        hinted = true;
    }

    @AfterEach
    void defaultDriver() {
        if (!hinted) {
            return;
        }
        // Back to the order the toolkit set when the library loaded.
        Sdl.get().setHint(Sdl.CAMERA_DRIVER_HINT, Sdl.defaultCameraDrivers().orElse(""));
    }

    @Test
    @DisplayName("starts the named driver, lists no camera, and releases the subsystem on close")
    void listsNothing() {
        try (var cameras = SdlCameras.open()) {
            assertEquals(Optional.of("dummy"), cameras.driver());
            assertEquals(List.of(), cameras.cameras());
            assertTrue(Sdl.get().wasInit().contains(SdlSubsystem.CAMERA));
        }
        assertTrue(!Sdl.get().wasInit().contains(SdlSubsystem.CAMERA), "the reference was released");
    }

    @Test
    @DisplayName("opening a camera that is not there is SDL's refusal, not a crash")
    void opensNothing() {
        try (var cameras = SdlCameras.open()) {
            assertThrows(SdlException.class, () -> cameras.open(1, null));
            assertThrows(
                    SdlException.class,
                    () -> cameras.open(1, SdlCameraSpec.of(SdlCameraPixelFormat.NV12, 640, 480, 30, 1)));
        }
    }

    @Test
    @DisplayName("closing a camera returns each frame to SDL before closing the device and releasing the subsystem")
    void borrowedFrames() throws ReflectiveOperationException {
        try (var arena = Arena.ofConfined()) {
            var layout = Layouts.SDL_SURFACE;
            var surface = arena.allocate(layout.layout());
            surface.set(JAVA_INT, layout.offsetOf("w"), 1);
            surface.set(JAVA_INT, layout.offsetOf("h"), 1);
            surface.set(JAVA_INT, layout.offsetOf("pitch"), 1);
            surface.set(ADDRESS, layout.offsetOf("pixels"), arena.allocate(1));
            var events = new ArrayList<String>();
            var image = MethodHandles.constant(MemorySegment.class, surface);
            var run = MethodHandles.lookup().findVirtual(Runnable.class, "run", MethodType.methodType(void.class));
            var release = run.bindTo((Runnable) () -> events.add("release"));
            var close = run.bindTo((Runnable) () -> events.add("close"));
            var stubs = Map.of(
                    "SDL_OpenCamera", stub(arena, FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS), image),
                    "SDL_AcquireCameraFrame", stub(arena, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS), image),
                    "SDL_ReleaseCameraFrame", stub(arena, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS), release),
                    "SDL_CloseCamera", stub(arena, FunctionDescriptor.ofVoid(ADDRESS), close));
            SymbolLookup lookup = name -> Optional.ofNullable(stubs.get(name));
            var calls = SdlCameraCalls.bind(lookup.or(NativeLibrary.get().lookup()));
            var camera = SdlCamera.open(calls, 1, null);
            try (camera) {
                var first = camera.acquire().orElseThrow();
                try (first;
                        var second = camera.acquire().orElseThrow()) {
                    camera.close();
                    assertThrows(IllegalStateException.class, camera::acquire);
                    assertTrue(events.isEmpty());
                    first.close();
                    assertEquals(List.of("release"), events);
                    assertTrue(Sdl.get().wasInit().contains(SdlSubsystem.CAMERA));
                    assertEquals(1, second.pixels().remaining());
                }
            }
            assertEquals(List.of("release", "release", "close"), events);
            assertFalse(Sdl.get().wasInit().contains(SdlSubsystem.CAMERA));
        }
    }

    @SuppressWarnings("restricted")
    private static MemorySegment stub(Arena arena, FunctionDescriptor descriptor, MethodHandle body) {
        var target =
                MethodHandles.dropArguments(body, 0, descriptor.toMethodType().parameterList());
        return Linker.nativeLinker().upcallStub(target, descriptor, arena);
    }

    @Test
    @DisplayName("refuses to be used once closed")
    void closed() {
        var cameras = SdlCameras.open();
        cameras.close();
        cameras.close();
        assertThrows(IllegalStateException.class, cameras::cameras);
    }
}
