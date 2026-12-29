### What the desktop provides at run time

On Linux, the packaged web view uses GTK 3 and the WebKitGTK 4.1 API.
It calls `webkit_web_view_evaluate_javascript`, available since
WebKitGTK 2.40. The API name alone does not identify the engine version.
Install the distribution's runtime package, including the web and
network helper processes. On Ubuntu 22.04 with updates, the package
is `libwebkit2gtk-4.1-0`. A system with only WebKitGTK 4.0 can run
Goldberry windows but cannot load the packaged WebView library.

If your application needs a web view, check `WebViews.isAvailable()`
on the destination and open a local page as part of installation
testing. The availability check loads the library. Opening a page
also exercises the engine's helper processes.

## To use the Gradle plugin

Use Gradle 9.1.0 or newer with a daemon running on JDK 25 or newer.
Set the Gradle JVM in your IDE as well. The project toolchain controls
Java compilation and weaving. Use JDK 25 for that toolchain. The
[application plugin](../goldberry-gradle-plugin.md) includes the weaver.
