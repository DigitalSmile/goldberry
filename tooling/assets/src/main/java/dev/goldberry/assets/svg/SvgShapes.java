package dev.goldberry.assets.svg;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/// Converts SVG's basic shapes into path data.
///
/// SVG has seven ways to describe an outline and Blend2D has one: a path. The
/// conversions below are the ones the SVG specification itself defines in its
/// "basic shapes" chapter — this is transcription, not interpretation, which is
/// why each is a few lines and why they can be checked against numbers.
///
/// It handles exactly what Lucide uses. Lucide is uniform by construction: a
/// 24×24 viewBox of 2px round strokes, no transforms, no fills, no gradients, no
/// nested groups. An icon set that used any of those would need a real SVG
/// renderer, and `IconCompiler` rejects unsupported shapes before emitting an icon
/// with missing geometry.
public final class SvgShapes {

    private SvgShapes() {
    }

    /// `<line x1 y1 x2 y2>` — a single segment.
    ///
    /// @param x1 start x coordinate
    /// @param y1 start y coordinate
    /// @param x2 end x coordinate
    /// @param y2 end y coordinate
    /// @return the path for the segment
    public static String line(double x1, double y1, double x2, double y2) {
        return "M" + n(x1) + " " + n(y1) + "L" + n(x2) + " " + n(y2);
    }

    /// `<polyline points>` — an open run of segments.
    ///
    /// An odd trailing coordinate is dropped, which is what the SVG
    /// specification says to do with a malformed point list.
    ///
    /// @param points the SVG coordinate list
    /// @return the open path, or an empty string when there are no pairs
    public static String polyline(String points) {
        return fromPoints(points, false);
    }

    /// Converts `<polygon points>` to a closed path.
    ///
    /// @param points the SVG coordinate list, ignoring an odd trailing coordinate
    /// @return the closed path, or an empty string when there are no pairs
    public static String polygon(String points) {
        return fromPoints(points, true);
    }

    /// Converts `<circle cx cy r>` to a closed path.
    ///
    /// @param cx center x coordinate
    /// @param cy center y coordinate
    /// @param r radius
    /// @return the path, or an empty string for a nonpositive radius
    public static String circle(double cx, double cy, double r) {
        return ellipse(cx, cy, r, r);
    }

    /// Converts `<ellipse cx cy rx ry>` using two half-arcs because an SVG arc
    /// with coincident endpoints draws nothing.
    ///
    /// @param cx center x coordinate
    /// @param cy center y coordinate
    /// @param rx horizontal radius
    /// @param ry vertical radius
    /// @return the closed path, or an empty string if either radius is nonpositive
    public static String ellipse(double cx, double cy, double rx, double ry) {
        if (rx <= 0 || ry <= 0) {
            // SVG says a zero or negative radius disables rendering of the shape.
            return "";
        }
        var left = n(cx - rx);
        var right = n(cx + rx);
        var middle = n(cy);
        var radii = n(rx) + " " + n(ry);
        return "M" + left + " " + middle
                + "A" + radii + " 0 1 0 " + right + " " + middle
                + "A" + radii + " 0 1 0 " + left + " " + middle
                + "Z";
    }

    /// `<rect x y width height rx ry>`, square-cornered or rounded.
    ///
    /// SVG's rule for the radii is that an omitted one mirrors the other, and
    /// that each is clamped to half the corresponding side. A zero resolved
    /// radius yields square corners.
    ///
    /// @param x left coordinate
    /// @param y top coordinate
    /// @param width horizontal extent
    /// @param height vertical extent
    /// @param rx horizontal corner radius, or a negative number for "not given"
    /// @param ry vertical corner radius, or a negative number for "not given"
    /// @return the path, or an empty string if either extent is nonpositive
    public static String rect(double x, double y, double width, double height, double rx, double ry) {
        if (width <= 0 || height <= 0) {
            return "";
        }

        var resolvedX = rx < 0 ? ry : rx;
        var resolvedY = ry < 0 ? rx : ry;
        if (resolvedX < 0) {
            resolvedX = 0;
        }
        if (resolvedY < 0) {
            resolvedY = 0;
        }
        resolvedX = Math.min(resolvedX, width / 2);
        resolvedY = Math.min(resolvedY, height / 2);

        if (resolvedX == 0 || resolvedY == 0) {
            return "M" + n(x) + " " + n(y)
                    + "H" + n(x + width)
                    + "V" + n(y + height)
                    + "H" + n(x)
                    + "Z";
        }

        var radii = n(resolvedX) + " " + n(resolvedY);
        return "M" + n(x + resolvedX) + " " + n(y)
                + "H" + n(x + width - resolvedX)
                + "A" + radii + " 0 0 1 " + n(x + width) + " " + n(y + resolvedY)
                + "V" + n(y + height - resolvedY)
                + "A" + radii + " 0 0 1 " + n(x + width - resolvedX) + " " + n(y + height)
                + "H" + n(x + resolvedX)
                + "A" + radii + " 0 0 1 " + n(x) + " " + n(y + height - resolvedY)
                + "V" + n(y + resolvedY)
                + "A" + radii + " 0 0 1 " + n(x + resolvedX) + " " + n(y)
                + "Z";
    }

    /// One number of a point list, or the token and the list it was found in.
    ///
    /// The error includes the original point list to identify the failing icon.
    private static double number(String token, String points) {
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "\"" + token + "\" in the point list \"" + points + "\" is not a number", e);
        }
    }

    /// Parses an SVG point list — numbers separated by whitespace, commas, or
    /// both, in any combination.
    ///
    /// @param points the SVG coordinate list
    /// @return x/y pairs in input order, omitting any unpaired final coordinate
    /// @throws IllegalArgumentException if a coordinate is malformed
    public static List<double[]> points(String points) {
        var numbers = new ArrayList<Double>();
        for (var token : points.trim().split("[\\s,]+")) {
            if (!token.isEmpty()) {
                numbers.add(number(token, points));
            }
        }
        var pairs = new ArrayList<double[]>(numbers.size() / 2);
        for (var i = 0; i + 1 < numbers.size(); i += 2) {
            pairs.add(new double[] {numbers.get(i), numbers.get(i + 1)});
        }
        return pairs;
    }

    private static String fromPoints(String points, boolean close) {
        var pairs = points(points);
        if (pairs.isEmpty()) {
            return "";
        }
        var out = new StringBuilder();
        for (var i = 0; i < pairs.size(); i++) {
            out.append(i == 0 ? "M" : "L")
                    .append(n(pairs.get(i)[0]))
                    .append(' ')
                    .append(n(pairs.get(i)[1]));
        }
        return close ? out.append('Z').toString() : out.toString();
    }

    /// Formats a coordinate as short as it can be without losing it.
    ///
    /// Whole numbers lose their `.0`. `Locale.ROOT` keeps decimal separators
    /// independent of the build machine's locale.
    static String n(double value) {
        if (value == Math.rint(value) && !Double.isInfinite(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%s", value);
    }
}
