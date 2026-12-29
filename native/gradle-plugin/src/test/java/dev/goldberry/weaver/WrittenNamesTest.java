package dev.goldberry.weaver;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.constant.ClassDesc;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// Every class name this weaver *writes* still names a class.
///
/// The weaver emits toolkit types as `ClassDesc` constants built from strings.
/// Only the tests depend on `:core`, so javac cannot check those names when
/// compiling the plugin.
///
/// When `BoundModel`, `FieldListeners`, `BindingRegistry` and `ActionRegistry`
/// moved into packages of their own, every one of those names was written here as
/// text. The build stayed green through the move; a woven native image would
/// have failed at class-load time, months later, with a `NoClassDefFoundError`
/// naming a package that no longer exists.
///
/// Resolve each constant by reflection to cover new names automatically.
@DisplayName("the names the weaver writes")
class WrittenNamesTest {

    /// The `ClassDesc` constants a weaver holds, as their binary names.
    private static List<String> writtenNames(Class<?> weaver) {
        var names = new ArrayList<String>();
        for (var field : weaver.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != ClassDesc.class) {
                continue;
            }
            field.setAccessible(true);
            try {
                var desc = (ClassDesc) field.get(null);
                names.add(desc.packageName().isEmpty()
                        ? desc.displayName()
                        : desc.packageName() + "." + desc.displayName());
            } catch (IllegalAccessException e) {
                throw new AssertionError("cannot read " + weaver.getName() + "." + field.getName(), e);
            }
        }
        assertTrue(names.size() > 5,
                "found only " + names + " -- this test reflects over the weaver's ClassDesc "
                        + "constants, and finding almost none means it is checking nothing");
        return names;
    }

    /// A name the weaver writes but whose class is deliberately absent here.
    ///
    /// `Inflatable$Catalog` and everything else in `:widgets` cannot be on this
    /// module's test path: `:widgets` is *woven by* this module, so depending on
    /// it would be a build cycle. `WidgetCatalogTest` in `:widgets` covers that
    /// half end to end — it fails if the service the weaver declared cannot be
    /// loaded, which is the same name arriving from the other direction.
    private static boolean isWidgets(String name) {
        return name.startsWith("dev.goldberry.widgets.");
    }

    private void assertAllResolve(Class<?> weaver) {
        var missing = new ArrayList<String>();
        for (var name : writtenNames(weaver)) {
            if (isWidgets(name)) {
                continue;
            }
            try {
                Class.forName(name, false, WrittenNamesTest.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                missing.add(name);
            }
        }
        assertTrue(missing.isEmpty(),
                weaver.getSimpleName() + " writes these names into woven bytecode and no class "
                        + "answers to them, so the weave compiles and the woven image does not "
                        + "start: " + missing);
    }

    @Test
    @DisplayName("resolve, for the model weaver")
    void modelWeaverNamesResolve() {
        assertAllResolve(ModelWeaver.class);
    }

    @Test
    @DisplayName("resolve, for the catalog weaver")
    void catalogWeaverNamesResolve() {
        assertAllResolve(CatalogWeaver.class);
    }
}
