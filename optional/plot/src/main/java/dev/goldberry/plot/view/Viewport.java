package dev.goldberry.plot.view;

/// A square in fractions of the fitted axes. Both axes zoom by the same factor.
record Viewport(double x, double y, double span) {

    static final Viewport FIT = new Viewport(0, 0, 1);
    private static final double MIN_SPAN = 1.0 / 64;

    Viewport zoom(double factor, double atX, double atY) {
        var next = Math.clamp(span / factor, MIN_SPAN, 1);
        return clamped(x + atX * (span - next), y + atY * (span - next), next);
    }

    Viewport pan(double dx, double dy) {
        return clamped(x + dx * span, y + dy * span, span);
    }

    Viewport reveal(double fx, double fy) {
        return clamped(Math.clamp(x, fx - span, fx), Math.clamp(y, fy - span, fy), span);
    }

    private static Viewport clamped(double x, double y, double span) {
        return new Viewport(Math.clamp(x, 0, 1 - span), Math.clamp(y, 0, 1 - span), span);
    }
}
