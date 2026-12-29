package dev.goldberry.weaver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ModuleDesc;
import java.lang.constant.PackageDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// The half of the catalog weaver that `:widgets` cannot test: the module-path registration.
///
/// Its test source set runs on the **class path**, so the `META-INF/services`
/// file is what the service loader reads there and the `provides` patched into
/// `module-info.class` is never exercised. That patch is what makes the scheme
/// work on the module path — where the module system ignores `META-INF/services`
/// entirely — so it is checked here, structurally, against a descriptor built for
/// the purpose.
@DisplayName("the catalog weaver")
class CatalogWeaverTest {

    private static final ClassDesc CD_CATALOG =
            ClassDesc.of("dev.goldberry.widgets.markup.WidgetCatalog");

    /// A module descriptor with one `requires` and one `exports`, so the patch
    /// has something to preserve.
    private static byte[] moduleInfo() {
        return ClassFile.of().buildModule(ModuleAttribute.of(
                ModuleDesc.of("com.example.widgets"), builder -> builder
                        .requires(ModuleDesc.of("java.base"), 0, null)
                        .exports(PackageDesc.of("com.example.widgets"), 0)));
    }

    private static ModuleAttribute moduleOf(byte[] bytes) {
        return ClassFile.of().parse(bytes).findAttribute(Attributes.module()).orElseThrow();
    }

    @Test
    @DisplayName("an incremental catalog follows a moved widget and disappears when the last markup is removed")
    void reconcilesIncrementalOutputs(@TempDir Path root) throws IOException {
        var descriptor = root.resolve("module-info.class");
        Files.write(descriptor, moduleInfo());
        var services = root.resolve("META-INF/services/dev.goldberry.widgets.markup.WidgetCatalog");
        var first = writeWidget(root, "com.example.widgets.control.Control", "control");
        var firstCatalog = first.resolveSibling("GoldberryCatalog.class");
        var woven = new ArrayList<String>();

        WeaverMain.weaveTree(root, woven, false, true);
        assertTrue(Files.isRegularFile(firstCatalog));
        assertEquals(List.of("com.example.widgets.control.GoldberryCatalog"), Files.readAllLines(services));

        Files.delete(first);
        var second = writeWidget(root, "com.example.widgets.text.Text", "text");
        var secondCatalog = second.resolveSibling("GoldberryCatalog.class");
        WeaverMain.weaveTree(root, woven, false, true);
        assertFalse(Files.exists(firstCatalog));
        assertTrue(Files.isRegularFile(secondCatalog));
        assertEquals(List.of("com.example.widgets.text.GoldberryCatalog"), Files.readAllLines(services));
        assertEquals(ClassDesc.of("com.example.widgets.text.GoldberryCatalog"),
                moduleOf(Files.readAllBytes(descriptor)).provides().getFirst().providesWith().getFirst().asSymbol());

        writeWidget(root, "com.example.widgets.text.Text", null);
        WeaverMain.weaveTree(root, woven, false, true);
        assertFalse(Files.exists(secondCatalog));
        assertFalse(Files.exists(services));
        assertTrue(moduleOf(Files.readAllBytes(descriptor)).provides().isEmpty());
    }

    @Test
    @DisplayName("a hand-written classpath registration takes precedence over generation")
    void preservesManualClasspathRegistration(@TempDir Path root) throws IOException {
        var services = root.resolve("META-INF/services/dev.goldberry.widgets.markup.WidgetCatalog");
        writeWidget(root, "com.example.widgets.Control", "control");
        WeaverMain.weaveTree(root, new ArrayList<>(), false, true);
        var manual = "com.example.widgets.HandWritten # registers the control itself";
        Files.writeString(services, Files.readString(services) + manual + "\n");

        WeaverMain.weaveTree(root, new ArrayList<>(), false, true);

        assertEquals(List.of(manual), Files.readAllLines(services));
    }

    @Test
    @DisplayName("an interface factory fails before the catalog is written")
    void rejectsInterfaceFactory(@TempDir Path root) throws IOException {
        var type = "com.example.widgets.Control";
        var widget = writeWidget(root, type, "control",
                ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT);

        var failure = assertThrows(WeaveException.class,
                () -> WeaverMain.weaveTree(root, new ArrayList<>(), false, true));

        assertTrue(failure.getMessage().contains(type));
        assertTrue(failure.getMessage().contains("interface"));
        assertTrue(failure.getMessage().contains("class"));
        assertFalse(Files.exists(widget.resolveSibling("GoldberryCatalog.class")));
        assertFalse(Files.exists(root.resolve("META-INF/services/dev.goldberry.widgets.markup.WidgetCatalog")));
    }

    @Test
    @DisplayName("a factory in another package must be public when its catalog is generated")
    void factoriesMustBeAccessibleFromTheirCatalog(@TempDir Path root) throws IOException {
        var type = "com.example.widgets.control.Control";
        writeWidget(root, "com.example.widgets.Anchor", null);
        var widget = writeWidget(root, type, "control", 0);
        WeaverMain.weaveTree(root, new ArrayList<>(), false, true);
        assertTrue(Files.isRegularFile(widget.resolveSibling("GoldberryCatalog.class")));

        writeWidget(root, "com.example.widgets.text.Text", "text");
        var failure = assertThrows(WeaveException.class,
                () -> WeaverMain.weaveTree(root, new ArrayList<>(), false, true));
        assertTrue(failure.getMessage().contains(type));
        assertTrue(failure.getMessage().contains("must be public"));

        writeWidget(root, type, "control");
        WeaverMain.weaveTree(root, new ArrayList<>(), false, true);
        assertTrue(Files.isRegularFile(root.resolve("com/example/widgets/GoldberryCatalog.class")));
    }

    @Test
    @DisplayName("manual catalogues can register package-private factories on both paths")
    void manualProvidersKeepTheirOwnAccessibilityRules(@TempDir Path root) throws IOException {
        var manualName = "com.example.widgets.HandWritten";
        var manual = ClassDesc.of(manualName);
        var descriptor = root.resolve("module-info.class");
        var services = root.resolve("META-INF/services/dev.goldberry.widgets.markup.WidgetCatalog");
        Files.write(descriptor, CatalogWeaver.provideCatalog(moduleInfo(), manual));
        Files.createDirectories(services.getParent());
        Files.write(services, List.of(manualName));
        writeWidget(root, "com.example.widgets.Anchor", null);
        writeWidget(root, "com.example.widgets.control.Control", "control", 0);
        writeWidget(root, "com.example.widgets.text.Text", "text", 0);

        WeaverMain.weaveTree(root, new ArrayList<>(), false, true);

        assertEquals(List.of(manualName), Files.readAllLines(services));
        assertEquals(manual,
                moduleOf(Files.readAllBytes(descriptor)).provides().getFirst().providesWith().getFirst().asSymbol());

        Files.write(descriptor, moduleInfo());
        assertThrows(WeaveException.class, () -> WeaverMain.weaveTree(root, new ArrayList<>(), false, true));
    }

    private static Path writeWidget(Path root, String type, String markup) throws IOException {
        return writeWidget(root, type, markup, ClassFile.ACC_PUBLIC);
    }

    private static Path writeWidget(Path root, String type, String markup, int flags) throws IOException {
        var path = root.resolve(type.replace('.', '/') + ".class");
        Files.createDirectories(path.getParent());
        Files.write(path, ClassFile.of().build(ClassDesc.of(type), builder -> {
            builder.withFlags(flags);
            if (markup != null) {
                builder.with(RuntimeVisibleAnnotationsAttribute.of(Annotation.of(
                        ClassDesc.of("dev.goldberry.widgets.markup.Markup"),
                        AnnotationElement.ofString("value", markup))));
                builder.withMethodBody("inflate", CatalogWeaver.INFLATE, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.aconst_null().areturn());
            }
        }));
        return path;
    }

    @Nested
    @DisplayName("patching a module descriptor")
    class Patching {

        @Test
        @DisplayName("adds the provides a named module needs")
        void addsProvides() {
            var catalog = ClassDesc.of("com.example.widgets.GoldberryCatalog");

            var patched = CatalogWeaver.provideCatalog(moduleInfo(), catalog);

            assertNotNull(patched);
            var module = moduleOf(patched);
            assertEquals(1, module.provides().size());
            assertEquals(CD_CATALOG, module.provides().getFirst().provides().asSymbol());
            assertEquals(List.of(catalog), module.provides().getFirst().providesWith()
                    .stream().map(entry -> entry.asSymbol()).toList());
        }

        @Test
        @DisplayName("and keeps everything else the module said")
        void keepsTheRest() {
            // A patch that dropped `requires java.base` would produce a module
            // that does not resolve, and the failure would be at launch rather
            // than here.
            var patched = CatalogWeaver.provideCatalog(
                    moduleInfo(), ClassDesc.of("com.example.widgets.GoldberryCatalog"));
            var module = moduleOf(patched);

            assertEquals("com.example.widgets", module.moduleName().name().stringValue());
            assertTrue(module.requires().stream().anyMatch(
                    r -> r.requires().name().stringValue().equals("java.base")));
            assertEquals(1, module.exports().size());
        }

        @Test
        @DisplayName("twice is a no-op, because the build rewrites in place")
        void idempotent() {
            var catalog = ClassDesc.of("com.example.widgets.GoldberryCatalog");
            var once = CatalogWeaver.provideCatalog(moduleInfo(), catalog);

            assertNull(CatalogWeaver.provideCatalog(once, catalog));
        }

        @Test
        @DisplayName("a hand-written provider stays when generation is disabled or moved")
        void preservesManualRegistration() {
            var manual = ClassDesc.of("com.example.widgets.HandWritten");
            var generated = ClassDesc.of("com.example.widgets.GoldberryCatalog");
            var declared = CatalogWeaver.provideCatalog(moduleInfo(), manual);

            assertNull(CatalogWeaver.reconcileCatalog(declared, generated, generated::equals));
            assertNull(CatalogWeaver.reconcileCatalog(declared, null, generated::equals));
        }

        @Test
        @DisplayName("an ordinary class is not a module descriptor")
        void notAModule() {
            assertNull(CatalogWeaver.provideCatalog(
                    Woven.bytesOf(CatalogWeaverTest.class),
                    ClassDesc.of("com.example.Catalog")));
        }
    }

    @Nested
    @DisplayName("where the catalog goes")
    class Placement {

        @Test
        @DisplayName("the package every widget shares")
        void rootPackage() {
            assertEquals("com.example.widgets", CatalogWeaver.rootPackage(List.of(
                    ClassDesc.of("com.example.widgets.controls.button.Button"),
                    ClassDesc.of("com.example.widgets.menu.Menu"),
                    ClassDesc.of("com.example.widgets.text.Text"))));
        }

        @Test
        @DisplayName("which is the package itself when they all sit in one")
        void onePackage() {
            assertEquals("com.example", CatalogWeaver.rootPackage(List.of(
                    ClassDesc.of("com.example.A"), ClassDesc.of("com.example.B"))));
        }

        @Test
        @DisplayName("and the default package when they share nothing")
        void nothingShared() {
            assertEquals("", CatalogWeaver.rootPackage(List.of(
                    ClassDesc.of("com.example.A"), ClassDesc.of("org.other.B"))));
        }

        @Test
        @DisplayName("never a package the module has no class in, because two modules"
                + " sharing one package is a LayerInstantiationException")
        void notAPackageSomebodyElseOwns() {
            // `:html`'s own shape: two widget trees whose only shared prefix is the
            // package `:core` keeps `Goldberry` and `Host` in. Writing the catalog
            // there would have been a module path that does not start at all, and no
            // class-path test could have seen it.
            var widgets = List.of(
                    ClassDesc.of("dev.goldberry.html.view.HtmlView"),
                    ClassDesc.of("dev.goldberry.markdown.view.MarkdownView"));
            var owned = Set.of(
                    "dev.goldberry.html",
                    "dev.goldberry.html.view",
                    "dev.goldberry.markdown",
                    "dev.goldberry.markdown.view");

            assertEquals("dev.goldberry.html", CatalogWeaver.rootPackage(widgets, owned));
        }

        @Test
        @DisplayName("the shared package itself when the module does own it")
        void theSharedOneWhenItIsOwned() {
            var widgets = List.of(
                    ClassDesc.of("com.example.widgets.controls.button.Button"),
                    ClassDesc.of("com.example.widgets.menu.Menu"));

            assertEquals("com.example.widgets",
                    CatalogWeaver.rootPackage(widgets, Set.of("com.example.widgets", "com.example.widgets.menu")));
        }

        @Test
        @DisplayName("and the first widget's own package when nothing between is owned")
        void asFarDownAsItHasTo() {
            var widgets = List.of(ClassDesc.of("com.example.deep.down.A"), ClassDesc.of("com.other.B"));

            assertEquals("com.example.deep.down",
                    CatalogWeaver.rootPackage(widgets, Set.of("com.example.deep.down", "com.other")));
        }

        @Test
        @DisplayName("and the shared package when the module's own packages are unknown")
        void nothingKnownIsTheOldAnswer() {
            // The one-argument form is still what a caller with no inventory gets, so
            // that this change cannot alter a build that has not been told about it.
            var widgets = List.of(ClassDesc.of("com.example.a.A"), ClassDesc.of("com.example.b.B"));

            assertEquals("com.example", CatalogWeaver.rootPackage(widgets, Set.of()));
        }
    }

    @Nested
    @DisplayName("the order names are registered in")
    class Order {

        @Test
        @DisplayName("is sorted, so the class file does not depend on the file system")
        void sorted() {
            // A build that produced a different class file on a different machine
            // would break every reproducibility claim the repository makes -- and
            // the list is what an unknown-node error prints, so hash order would
            // be a worse thing to read than alphabetical.
            var widgets = new java.util.LinkedHashMap<String, ClassDesc>();
            widgets.put("toggle", ClassDesc.of("a.Toggle"));
            widgets.put("button", ClassDesc.of("a.Button"));
            widgets.put("radio-group", ClassDesc.of("a.RadioGroup"));

            assertEquals(List.of("button", "radio-group", "toggle"),
                    List.copyOf(CatalogWeaver.sorted(widgets).keySet()));
        }

        @Test
        @DisplayName("and a module with no widgets gets no catalog at all")
        void noWidgets() {
            assertNull(CatalogWeaver.catalog("com.example", Map.of()));
        }
    }
}
