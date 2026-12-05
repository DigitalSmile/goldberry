# Canvas, images and QR codes

## `svg-view`

The view uses the SVG's authored dimensions for layout and rasterizes at the
size it draws. A large drawing can therefore be used as a thumbnail. SVG
files and classpath resources over 16 MiB report a load error.
