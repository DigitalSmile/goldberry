package dev.goldberry.natives.sdl.desktop;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.goldberry.natives.NativeLibrary;
import dev.goldberry.natives.NativeLibraryRequirement;
import dev.goldberry.natives.sdl.SdlException;

/// A tray that can refuse an insertion and call the installed handler without a desktop.
class SdlTrayFailureTest {
    private final Arena arena = Arena.ofConfined();
    private final List<MemorySegment> entries = new ArrayList<>();
    private int failAt;
    private MemorySegment callback;
    private SdlTray tray;

    @BeforeEach
    void open() throws ReflectiveOperationException {
        NativeLibraryRequirement.enforce();
        var stubs = Map.of(
                "SDL_CreateTray", stub("create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)),
                "SDL_CreateTrayMenu", stub("menu", FunctionDescriptor.of(ADDRESS, ADDRESS)),
                "SDL_DestroyTray", stub("destroy", FunctionDescriptor.ofVoid(ADDRESS)),
                "SDL_InsertTrayEntryAt",
                        stub("insert", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT)),
                "SDL_RemoveTrayEntry", stub("remove", FunctionDescriptor.ofVoid(ADDRESS)),
                "SDL_SetTrayEntryCallback", stub("listen", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS)));
        SymbolLookup lookup = name -> Optional.ofNullable(stubs.get(name));
        tray = SdlTray.open(lookup.or(NativeLibrary.get().lookup()), null, null, List.of())
                .orElseThrow();
    }

    @AfterEach
    void close() {
        try (arena) {
            if (tray != null) {
                tray.close();
            }
        }
    }

    @Test
    void aFailedHandlerAppliesItsMenuOnce() throws Throwable {
        var heard = new ArrayList<String>();
        var queued = SdlTrayItem.command("Open", checked -> heard.add("queued"));
        tray.rows(List.of(SdlTrayItem.command("Open", checked -> {
            tray.rows(List.of(queued, SdlTrayItem.separator()));
            throw new IllegalStateException("failed click");
        })));
        click();
        assertEquals(2, entries.size());
        tray.rows(List.of(SdlTrayItem.command("Open", checked -> heard.add("new"))));
        click();
        click();
        assertEquals(List.of("new", "new"), heard);
    }

    @Test
    void aFailedRebuildRemovesPartialRowsBeforeRetry() throws Throwable {
        var heard = new ArrayList<String>();
        var command = SdlTrayItem.command("Open", checked -> heard.add("open"));
        var replacement = List.of(command, SdlTrayItem.separator());
        tray.rows(List.of(command));
        failAt = 2;
        assertThrows(SdlException.class, () -> tray.rows(replacement));
        assertTrue(entries.isEmpty());
        failAt = 0;
        tray.rows(replacement);
        assertEquals(2, entries.size());
        click();
        assertEquals(List.of("open"), heard);
    }

    @SuppressWarnings("restricted")
    private MemorySegment stub(String method, FunctionDescriptor descriptor) throws ReflectiveOperationException {
        var target = MethodHandles.lookup().findVirtual(SdlTrayFailureTest.class, method, descriptor.toMethodType());
        return Linker.nativeLinker().upcallStub(target.bindTo(this), descriptor, arena);
    }

    private MemorySegment create(MemorySegment icon, MemorySegment tooltip) {
        return arena.allocate(1);
    }

    private MemorySegment menu(MemorySegment handle) {
        return arena.allocate(1);
    }

    private void destroy(MemorySegment handle) {
        entries.clear();
    }

    private MemorySegment insert(MemorySegment menu, int index, MemorySegment label, int flags) {
        if (entries.size() + 1 == failAt) {
            return MemorySegment.NULL;
        }
        var entry = arena.allocate(1);
        entries.add(entry);
        return entry;
    }

    private void remove(MemorySegment entry) {
        entries.remove(entry);
    }

    private void listen(MemorySegment entry, MemorySegment handler, MemorySegment userdata) {
        callback = handler;
    }

    @SuppressWarnings("restricted")
    private void click() throws Throwable {
        var handler = Linker.nativeLinker().downcallHandle(callback, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        handler.invokeExact(MemorySegment.NULL, entries.getFirst());
    }
}
