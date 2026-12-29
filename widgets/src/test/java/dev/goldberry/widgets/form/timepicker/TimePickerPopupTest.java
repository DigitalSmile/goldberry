package dev.goldberry.widgets.form.timepicker;

import static dev.goldberry.widgets.TestLoop.afterPopups;
import static dev.goldberry.widgets.TestLoop.afterRepaint;
import static dev.goldberry.widgets.TestLoop.popups;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteOrder;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.goldberry.Application;
import dev.goldberry.Goldberry;
import dev.goldberry.Host;
import dev.goldberry.RendererRequirement;
import dev.goldberry.css.Stylesheet;
import dev.goldberry.css.Theme;
import dev.goldberry.css.contrast.Contrast;
import dev.goldberry.input.key.Key;
import dev.goldberry.junit.DrivenRuntime;
import dev.goldberry.render.backend.headless.HeadlessPopup;
import dev.goldberry.render.event.BackendEvent;
import dev.goldberry.widget.Widget;
import dev.goldberry.widgets.Controls;
import dev.goldberry.widgets.core.Column;

class TimePickerPopupTest {

    private static final int SDL_LEFT_ALT = 0x0100;

    @ParameterizedTest
    @EnumSource(Theme.class)
    @Timeout(20)
    void arrowsMoveTheRingThenTurnOnlyTheActiveWheel(Theme theme) {
        RendererRequirement.enforce();
        var chosen = new ArrayList<LocalTime>();
        var runtime = DrivenRuntime.install();
        var backend = runtime.backend();
        try {
            Goldberry.launch(new Application() {
                @Override
                public Widget root() {
                    return new Column(new TimePicker(chosen::add).fallback(LocalTime.of(9, 30)));
                }

                @Override
                public List<Stylesheet> stylesheets() {
                    return Controls.stylesheets(theme);
                }

                @Override
                public void start(Host host) {
                    runtime.afterTheFirstFrame(host, () -> {
                        var owner = backend.windows().getFirst();
                        backend.post(new BackendEvent.KeyPressed(owner, Key.TAB.sdlKeycode(), 0, false));
                        backend.post(new BackendEvent.KeyPressed(owner, Key.DOWN.sdlKeycode(), SDL_LEFT_ALT, false));
                        afterPopups(host, backend, 1, () -> {
                            var popup = popups(backend).getFirst();
                            var before = popup.presentCount();
                            assertActive(popup, true);
                            backend.post(new BackendEvent.KeyPressed(owner, Key.RIGHT.sdlKeycode(), 0, false));
                            afterRepaint(host, popup, before, () -> {
                                assertActive(popup, false);
                                backend.post(new BackendEvent.KeyPressed(owner, Key.DOWN.sdlKeycode(), 0, false));
                                runtime.afterTheNextPump(Goldberry::stop);
                            });
                        });
                    });
                }
            });
        } finally {
            runtime.shutdown();
        }
        assertEquals(List.of(LocalTime.of(9, 31)), chosen);
    }

    /// Halfway down the popup both cells are selected. Their inner edges straddle a 4px gap.
    private static void assertActive(HeadlessPopup popup, boolean hours) {
        var frame = popup.lastFrame().orElseThrow();
        var pixels = frame.pixels().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        var middle = frame.size().height() / 2 * frame.stride() + frame.size().width() / 2 * 4;
        var fill = pixels.getInt(middle - 7 * 4);
        assertEquals(fill, pixels.getInt(middle + 6 * 4));
        var left = pixels.getInt(middle - 3 * 4);
        var right = pixels.getInt(middle + 2 * 4);
        assertEquals(fill, hours ? right : left);
        assertTrue(Contrast.meets(fill, hours ? left : right, Contrast.NON_TEXT_FLOOR));
    }
}
