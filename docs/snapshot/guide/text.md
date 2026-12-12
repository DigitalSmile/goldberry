# Text, fonts and icons

## Selection and editing

`TextEdit` and `MarkedEdit` take Java string offsets. If an offset falls
inside a displayed character, the caret or selection endpoint moves back to
the start of that character. For example, `new TextEdit("🥐", 1, 1)` places
the caret before the croissant. Delete removes the whole character.

Double-clicking, moving by word and deleting by word keep a flag or a
joined emoji together. A selection made from right to left keeps its
direction.

## Images

When a window resizes, each view of a scalable image requests its latest
size. The frame can show a scaled copy while the document draws that size
in the background. If one raster would exceed the shared 64 MiB cache
budget, the frame keeps scaling an existing raster. At high zoom the
picture can look softer.

For a sprite such as `kit.png#xywh=12,0,8,8`, the stylesheet tries the
original image if the doubled rectangle exceeds the integer range.
Calling `ImageAddress.atDensity` directly raises `ArithmeticException`
on overflow.

Two plugins can use the same `classpath:` path for different images.
The widget and stylesheet loaders keep the pictures and crops separate
by class loader. For a resource relative to a class, the class identifies
the owner. Treat `ImageSource.key()` as a cache key for this process only.

The shared loader returns a separate future for each request. Canceling
one leaves other views free to use the decoded image. An encoded byte
source keeps a private copy, so you can reuse the original array.

### The clipboard

`clipboard.write(Map.of())` clears both text and byte formats. In a
headless test, a refused write or a lazy offer with a null type or
supplier leaves the previous contents intact. Listeners hear only
accepted changes.

## Words in the user's language

An exact case such as `=1.0` matches the number `1`. For a
`BigDecimal`, the plural marker `#` keeps visible fraction digits,
including trailing zeros. In English, `1` can display as “1 file” and
`1.0` as “1.0 files”.

Plural categories use the absolute integer part of the count after
applying any offset. That magnitude and the numeric fraction operands
must each fit in a signed `long`. Category selection throws
`ArithmeticException` outside this range, including for `Long.MIN_VALUE`
with no offset.
