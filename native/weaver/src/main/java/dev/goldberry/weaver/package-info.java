/// The weaver: a build step that rewrites a module's compiled classes in place,
/// between `compileJava` and `jar`, with the JDK's class-file API.
///
/// Model weaving rewires `@Bind` fields and `@Action` calls for a native image.
/// Catalogue generation collects a module's `@Markup` widgets into a
/// `WidgetCatalog` provider. Unsupported models fail the build with a
/// diagnostic identifying the offending member.
///
/// The Gradle plugin invokes this build-time tool with the required mode.
/// A library with `@Markup` widgets needs its catalogue on the JVM and in a
/// native image. Model weaving is required for native images.
///
/// Read more: [Ahead-of-time binding](https://goldberry.dev/docs/ahead-of-time-binding.html).
package dev.goldberry.weaver;
