package dev.goldberry.widget.semantics;

import org.jspecify.annotations.Nullable;

/// The role, accessible name and live-region priority a widget reports to the
/// semantics tree.
///
/// ```java
/// @Override public Role role()                       { return Role.STATUS; }
/// @Override public @Nullable String accessibleName() { return attributes.name(); }
/// ```
///
/// Implement this interface for a focusable control or for content that should
/// be present in the tree. For example, a scroll viewport reports a region and
/// a non-interactive paragraph can report the text it displays.
///
/// Read more:
/// [Semantics: a role and a name](https://goldberry.dev/docs/guide/writing-a-widget.html#semantics-a-role-and-a-name).
public interface Semantics {

    /// What this widget is.
    Role role();

    /// What it is called, or null when it has no name of its own.
    ///
    /// Null is an answer and not an omission: a `tab-close` button is named by
    /// the tab it belongs to, and a scroll viewport is usually named by whatever
    /// is above it. What the sweep forbids is a widget that has neither a name
    /// nor a reason recorded for not having one.
    ///
    /// The text is the **user's**, so it is whatever the widget was labelled
    /// with: not an id, not a CSS class, and not a type name.
    default @Nullable String accessibleName() {
        return null;
    }

    /// The widget's live-region priority, independent of [#role()].
    /// The default is [Live#OFF].
    default Live live() {
        return Live.OFF;
    }
}
