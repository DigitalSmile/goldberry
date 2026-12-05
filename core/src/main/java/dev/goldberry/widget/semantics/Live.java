package dev.goldberry.widget.semantics;

/// The announcement priority a widget reports in the semantics tree.
///
/// A toast reports [#POLITE] so its appearance can be distinguished from
/// ordinary content and urgent announcements. These values are available to
/// application tests through the tree. The platform screen-reader bridge is on hold.
///
/// Read more:
/// [Semantics: a role and a name](https://goldberry.dev/docs/guide/writing-a-widget.html#semantics-a-role-and-a-name).
public enum Live {

    /// The default priority for ordinary content.
    OFF,

    /// Requests an announcement at the next pause.
    POLITE,

    /// Requests an immediate announcement that may interrupt speech.
    ASSERTIVE,
}
