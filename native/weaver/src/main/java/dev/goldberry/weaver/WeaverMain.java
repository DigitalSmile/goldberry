package dev.goldberry.weaver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// Weaves a directory of compiled classes, in place.
///
/// What the `goldberry.weave` Gradle tasks run, between `compileJava` and `jar`.
/// A plain `main` rather than a Gradle plugin class, so the weaver is a program
/// with an argument and an exit code — runnable from any build, from a script,
/// and from a terminal when somebody wants to see what it did to one class.
///
/// ```
/// java -jar goldberry-weaver.jar build/classes/java/main
/// java -jar goldberry-weaver.jar --catalog build/classes/java/main
/// java -jar goldberry-weaver.jar --models  build/classes/java/main
/// ```
///
/// ## Two halves, and they are wanted at different times
///
/// The weaver does two unrelated jobs to the same tree, and a build asks for
/// them separately:
///
/// - `--models` rewires `@Bind` fields and writes the `@Action` call sites. Only
///   a **native image** needs it: an ordinary jar binds the same annotations at
///   run time, so running this over a jar buys speed and costs a build step.
/// - `--catalog` writes the module's `WidgetCatalog` from its `@Markup` widgets
///   and declares it. **Every** build needs it, image or not: there is no runtime
///   equivalent — finding annotated classes at run time would mean scanning the
///   path, which is the thing a `provides` exists to avoid.
///
/// Neither flag means both, which is what a build that wants the lot writes.
///
/// ## It rewrites in place, and says what it touched
///
/// A class the requested halves have nothing to do to is not rewritten at all —
/// not re-serialised, not touched — so the task is incremental in the only way
/// that matters and a build that changes nothing changes no timestamps.
///
/// Read more: [Ahead-of-time binding](https://goldberry.dev/docs/ahead-of-time-binding.html#adding-it-to-a-build).
public final class WeaverMain {

    private WeaverMain() {
    }

    /// @param args `--models`, `--catalog`, or neither, then one or more
    ///        directories of compiled classes
    public static void main(String[] args) {
        var models = false;
        var catalog = false;
        var roots = new ArrayList<String>();
        for (var argument : args) {
            switch (argument) {
                case "--models" -> models = true;
                case "--catalog" -> catalog = true;
                default -> {
                    if (argument.startsWith("--")) {
                        System.err.println("goldberry: unknown option " + argument);
                        System.exit(2);
                        return;
                    }
                    roots.add(argument);
                }
            }
        }
        if (roots.isEmpty()) {
            System.err.println("usage: WeaverMain [--models] [--catalog] <classes-dir>...");
            System.exit(2);
            return;
        }
        // Neither named is both named: the flags narrow, and a build that says
        // nothing gets what the weaver always did.
        if (!models && !catalog) {
            models = true;
            catalog = true;
        }
        var woven = new ArrayList<String>();
        try {
            for (var argument : roots) {
                weaveTree(Path.of(argument), woven, models, catalog);
            }
        } catch (WeaveException e) {
            // The message names the member and says what is wrong with it. A
            // stack trace through the class-file API would bury that.
            System.err.println("goldberry: " + e.getMessage());
            System.exit(1);
            return;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (var name : woven) {
            System.out.println("goldberry: wove " + name);
        }
    }

    /// Weaves every class under `root`, collecting the names it changed.
    ///
    /// The first scan records every superclass in the tree, including ordinary
    /// classes that can sit between two models in an inheritance chain.
    ///
    /// @throws WeaveException if any `@Model` below it is one the toolkit refuses
    public static void weaveTree(Path root, List<String> woven) throws IOException {
        weaveTree(root, woven, true, true);
    }

    /// The same, doing only the halves asked for.
    ///
    /// @param models whether to rewire `@Bind` fields and write `@Action` call
    ///        sites — what a native image needs and a jar does not
    /// @param catalog whether to write the module's `WidgetCatalog` — what every
    ///        build needs, because nothing finds `@Markup` widgets at run time
    /// @throws WeaveException if any `@Model` below it is one the toolkit refuses
    public static void weaveTree(Path root, List<String> woven, boolean models, boolean catalog)
            throws IOException {

        if (!Files.isDirectory(root)) {
            return;
        }
        List<Path> classes;
        try (var tree = Files.walk(root)) {
            classes = tree.filter(p -> p.toString().endsWith(".class")).toList();
        }
        var rewired = new LinkedHashMap<String, ModelWeaver.Rewired>();
        var modelHosts = new HashMap<String, String>();
        var parents = new HashMap<String, String>();
        var widgets = new LinkedHashMap<String, ClassDesc>();
        var packagePrivateWidgets = new HashSet<ClassDesc>();
        var generated = new HashMap<String, Path>();
        // Every package this module has a class in, which is what decides where the
        // catalog may be written: a package two modules share is a
        // LayerInstantiationException rather than a warning (see
        // `CatalogWeaver.rootPackage`).
        var owned = new HashSet<String>();
        Path descriptor = null;
        for (var file : classes) {
            var bytes = Files.readAllBytes(file);
            if (file.getFileName().toString().equals("module-info.class")) {
                descriptor = file;
                continue;
            }
            var compiled = ClassFile.of().parse(bytes);
            if (models) {
                var name = compiled.thisClass().asInternalName();
                parents.put(name, compiled.superclass().map(parent -> parent.asInternalName()).orElse(null));
                var model = ModelWeaver.rewired(compiled);
                if (model != null) {
                    rewired.put(name, model);
                    modelHosts.put(name, ModelWeaver.nestHost(compiled));
                }
            }
            if (!catalog) {
                continue;
            }
            var type = compiled.thisClass().asSymbol();
            if (file.getFileName().toString().equals(CatalogWeaver.CATALOG_CLASS + ".class")
                    && CatalogWeaver.isGeneratedCatalog(compiled)) {
                generated.put(binaryName(type), file);
                continue;
            }
            owned.add(type.packageName());
            var node = CatalogWeaver.markupName(bytes);
            var clash = node == null ? null : widgets.put(node, type);
            if (node != null && !compiled.flags().has(AccessFlag.PUBLIC)) {
                packagePrivateWidgets.add(type);
            }
            if (clash != null) {
                throw new WeaveException("both " + clash.displayName() + " and "
                        + type.displayName() + " claim the markup name \"" + node + "\";"
                        + " a document writing it would get whichever the build saw last");
            }
        }
        // Which models are written to from outside their own nest, so their
        // setters -- and only theirs -- have to open up to the package. A model
        // whose actions are a nested class keeps everything private.
        var open = new HashSet<String>();
        if (models) {
            for (var name : rewired.keySet()) {
                var seen = new HashSet<String>();
                for (var parent = parents.get(name); parent != null; parent = parents.get(parent)) {
                    if (!seen.add(parent)) {
                        throw new WeaveException("Cyclic superclass chain for " + name.replace('/', '.'));
                    }
                    ModelWeaver.checkParent(name, parent, rewired);
                }
            }
            for (var file : classes) {
                var compiled = ClassFile.of().parse(file);
                var host = ModelWeaver.nestHost(compiled);
                for (var written : ModelWeaver.modelsWrittenBy(compiled, rewired, parents.keySet())) {
                    if (!host.equals(modelHosts.get(written))) {
                        open.add(written);
                    }
                }
            }
            for (var file : classes) {
                weaveFile(file, rewired, open, woven);
            }
        }
        if (catalog) {
            writeCatalog(root, descriptor, widgets, packagePrivateWidgets, owned, generated, woven);
        }
    }

    /// Reconciles the module's generated [WidgetCatalog] and its registrations.
    ///
    /// Three artefacts, because a jar has to work in both worlds: the catalog
    /// class itself, a `provides` patched into `module-info.class` for the module
    /// path, and a `META-INF/services` entry for the class path. A module with no
    /// `@Markup` widget gets none of them.
    private static void writeCatalog(Path root, Path descriptor,
            Map<String, ClassDesc> widgets, Set<ClassDesc> packagePrivateWidgets, Set<String> owned,
            Map<String, Path> generated, List<String> woven)
            throws IOException {
        var services = root.resolve("META-INF/services/dev.goldberry.widgets.markup.WidgetCatalog");
        var before = Files.isRegularFile(services) ? Files.readAllLines(services) : List.<String>of();
        var after = new ArrayList<>(before);
        after.removeIf(line -> wasGenerated(root, generated, serviceProvider(line)));
        var registerClasspath = after.stream().map(WeaverMain::serviceProvider).allMatch(String::isEmpty);
        String name = null;
        if (!widgets.isEmpty()) {
            var ordered = CatalogWeaver.sorted(widgets);
            var pkg = CatalogWeaver.rootPackage(List.copyOf(ordered.values()), owned);
            if (registerClasspath || (descriptor != null && !CatalogWeaver.hasManualProvider(
                    Files.readAllBytes(descriptor), type -> wasGenerated(root, generated, binaryName(type))))) {
                for (var widget : ordered.values()) {
                    if (packagePrivateWidgets.contains(widget) && !widget.packageName().equals(pkg)) {
                        throw new WeaveException("@Markup factory class " + binaryName(widget)
                                + " must be public to be used by the catalog in package " + pkg);
                    }
                }
            }
            var bytes = Objects.requireNonNull(CatalogWeaver.catalog(pkg, ordered), "a catalog for widgets");
            name = pkg.isEmpty() ? CatalogWeaver.CATALOG_CLASS : pkg + "." + CatalogWeaver.CATALOG_CLASS;
            var target = fileOf(root, name.replace('.', '/'));
            if (Files.exists(target) && !generated.containsKey(name)) {
                throw new WeaveException("the generated catalog would replace the existing class " + name);
            }
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            woven.add(name + " (" + ordered.size() + " widgets)");
            if (registerClasspath) {
                after.add(name);
            }
        }
        if (descriptor != null) {
            var patched = CatalogWeaver.reconcileCatalog(Files.readAllBytes(descriptor),
                    name == null ? null : ClassDesc.of(name),
                    type -> wasGenerated(root, generated, binaryName(type)));
            if (patched != null) {
                Files.write(descriptor, patched);
                woven.add("module-info (WidgetCatalog registration)");
            }
        }
        if (after.isEmpty()) {
            Files.deleteIfExists(services);
        } else if (!before.equals(after)) {
            Files.createDirectories(services.getParent());
            Files.write(services, after);
        }
        for (var old : generated.entrySet()) {
            if (!old.getKey().equals(name)) {
                Files.deleteIfExists(old.getValue());
            }
        }
    }

    private static boolean wasGenerated(Path root, Map<String, Path> generated, String name) {
        return generated.containsKey(name)
                || ((name.equals(CatalogWeaver.CATALOG_CLASS) || name.endsWith("." + CatalogWeaver.CATALOG_CLASS))
                        && !Files.exists(fileOf(root, name.replace('.', '/'))));
    }

    private static String serviceProvider(String line) {
        var comment = line.indexOf('#');
        return (comment < 0 ? line : line.substring(0, comment)).strip();
    }

    private static String binaryName(ClassDesc type) {
        return type.descriptorString().substring(1, type.descriptorString().length() - 1).replace('/', '.');
    }

    /// Where a class with this internal name was compiled to.
    private static Path fileOf(Path root, String internalName) {
        return root.resolve(internalName + ".class");
    }

    private static void weaveFile(Path file, Map<String, ModelWeaver.Rewired> models,
            Set<String> open, List<String> woven)
            throws IOException {

        byte[] result;
        try {
            result = ModelWeaver.weave(Files.readAllBytes(file), models, open);
        } catch (WeaveException e) {
            throw new WeaveException(e.getMessage() + "\n  (in " + file + ")", e);
        }
        if (result != null) {
            Files.write(file, result);
            woven.add(file.getFileName().toString().replace(".class", ""));
        }
    }
}
