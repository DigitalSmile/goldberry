package dev.goldberry.widgets.form.parts;

import java.util.HashSet;
import java.util.Set;

/// Shared style state for editors that still allow selection while read-only.
public final class EditorClasses {
    private EditorClasses() {}

    /// Preserves application classes when adding the editor's read-only state.
    public static Set<String> of(Set<String> classes, boolean readOnly) {
        if (!readOnly) {
            return classes;
        }
        var result = new HashSet<>(classes);
        result.add("read-only");
        return Set.copyOf(result);
    }
}
