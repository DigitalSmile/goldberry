package dev.goldberry.widget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import dev.goldberry.css.StyleElement;
import dev.goldberry.input.select.TextSelection;
import dev.goldberry.log.Logs;
import dev.goldberry.widget.style.StyleScope;

/// The element tree, and the rebuild schedule that drives it.
///
/// Owns the root element and the set of elements waiting to be rebuilt. A window
/// makes one for its root widget; a test or a golden image makes one with no
/// window behind it.
///
/// ```java
/// var tree = new ElementTree(new Counter("clicks"));
/// tree.flush();   // rebuilds whatever a setState marked dirty
/// ```
///
/// `setState` marks an element dirty and returns, and exactly one [#flush()] per
/// frame turns however many marks arrived into at most one build each. The tree
/// is confined to the UI thread, like everything above the backend SPI.
///
/// Read more:
/// [Writing a widget](https://goldberry.dev/docs/guide/writing-a-widget.html#the-three-shapes).
public final class ElementTree {

    private static final Logger LOG = Logs.of(ElementTree.class);

    /// A build that schedules a build that schedules a build. Ten passes is far
    /// more than any legitimate settle and small enough to stop quickly.
    private static final int MAX_PASSES = 10;

    private Element root;
    private final Set<Element> dirty = new LinkedHashSet<>();

    /// The window every element in this tree is being built into, or null.
    ///
    /// Held on the tree rather than on each element because it is the same
    /// answer for all of them, and because a popup's tree has a different one
    /// from the window that opened it.
    private final dev.goldberry.@Nullable Host host;

    /// The selected words in this tree's plain text boxes, if any: the
    /// renderer registers what each frame drew under `user-select: text` or
    /// `all`, and the router drives the gesture. One per tree, as a browser
    /// keeps one per document.
    private final TextSelection<Element> textSelection = new TextSelection<>();

    /// Builds a tree from a root widget, with no window behind it.
    ///
    /// What a widget test and a golden image build. A control that wants a popup
    /// finds [BuildContext#host()] empty and stays closed.
    public ElementTree(Widget root) {
        this(root, null);
    }

    /// Builds a tree from a root widget, into `host`.
    ///
    /// The first build happens here, so the tree is usable the moment it exists.
    ///
    /// @param host the window this tree is drawn in, or null for a tree with no
    ///             window — a measurement, a test, a still picture
    public ElementTree(Widget root, dev.goldberry.@Nullable Host host) {
        Objects.requireNonNull(root, "root");
        this.host = host;
        this.root = new Element(this, null, root);
        this.root.rebuild();
        // Deliberately NOT clearing `dirty` here. A setState during the very
        // first build is legal, and discarding it -- which an earlier version of
        // this constructor did -- lost the change silently and produced a tree
        // one build behind its own state.
    }

    /// Whether the window this tree is drawn in is not the one the user is
    /// working in: what `:window-inactive` matches.
    private boolean windowInactive;

    /// Whether `:window-inactive` matches every element of this tree.
    public boolean windowInactive() {
        return windowInactive;
    }

    /// Says whether the window is inactive, and restyles the tree when that
    /// changed: every element's answer to `:window-inactive` moved at once.
    ///
    /// @return whether it changed
    public boolean windowInactive(boolean value) {
        if (windowInactive == value) {
            return false;
        }
        windowInactive = value;
        restyle();
        return true;
    }

    /// The selection of plain text in this tree. See [TextSelection].
    public TextSelection<Element> textSelection() {
        return textSelection;
    }

    /// The mounted root element of this tree.
    public Element root() {
        return root;
    }

    /// The resolver this tree is currently being drawn with, or null before the
    /// first render.
    ///
    /// Held here because the question it answers is the tree's rather than any
    /// node's, "which stylesheets are in force", and because the node that needs
    /// to ask is often one that has never resolved a style of its own: a
    /// composition node in the hover chain has no cache and no resolver, and
    /// treating that as "unknown, be conservative" would re-resolve the whole
    /// tree on every click.
    private dev.goldberry.css.cascade.@Nullable StyleResolver styleResolver;

    /// Told by the renderer at the start of every frame.
    public void styleResolver(dev.goldberry.css.cascade.StyleResolver resolver) {
        this.styleResolver = resolver;
    }

    dev.goldberry.css.cascade.@Nullable StyleResolver styleResolver() {
        return styleResolver;
    }

    /// The element this tree was opened from, when it is a popup's.
    private @Nullable StyleElement openedFrom;

    /// Says which element opened this tree, so its root's
    /// [StyleElement#selectorParent()] is that element and a descendant or
    /// child combinator reaches in from the window underneath. Set before the
    /// first frame styles anything; a later change wants [#restyle()].
    ///
    /// @param opener the element, or null for a tree opened from nothing
    public void openedFrom(@Nullable StyleElement opener) {
        this.openedFrom = opener;
    }

    /// The element this tree was opened from, or null.
    public @Nullable StyleElement openedFrom() {
        return openedFrom;
    }

    /// Drops every style this tree has resolved, so the next frame resolves
    /// them again: for a change outside the tree that its selectors can read.
    public void restyle() {
        root.invalidateStyle();
    }

    /// What this frame did to the tree — see [FrameTrace]. Always present and
    /// only written to when tracing is on.
    private final FrameTrace trace = new FrameTrace();

    /// The counters and traversal measurements for this tree's frame.
    public FrameTrace trace() {
        return trace;
    }

    /// The window this tree is built into, or empty — [BuildContext#host()]'s
    /// answer, held once for the whole tree.
    java.util.Optional<dev.goldberry.Host> host() {
        return java.util.Optional.ofNullable(host);
    }

    /// Whether anything is waiting to be rebuilt.
    ///
    /// What a frame loop asks before deciding it has nothing to do.
    public boolean needsBuild() {
        return !dirty.isEmpty();
    }

    /// Rebuilds every dirty element.
    ///
    /// Shallowest first. A parent's rebuild can replace a child's whole subtree,
    /// and rebuilding the child first would be work thrown away — or worse, a
    /// build on an element that is about to be unmounted.
    ///
    /// Repeats while builds mark more elements dirty, because a `setState` during
    /// a build is legal and has to settle before the frame is painted. It stops
    /// after [#MAX_PASSES] and says so rather than spinning: a build that always
    /// dirties itself is an application bug, and a frozen window with no message
    /// is a bad way to report it.
    ///
    /// @return how many elements were rebuilt
    public int flush() {
        var built = 0;
        for (var pass = 0; pass < MAX_PASSES; pass++) {
            if (dirty.isEmpty()) {
                return built;
            }
            var batch = new ArrayList<>(dirty);
            dirty.clear();
            batch.sort(Comparator.comparingInt(Element::depth));

            for (var element : batch) {
                // A shallower rebuild earlier in this pass may have replaced or
                // unmounted this one.
                if (element.isMounted() && element.needsBuild()) {
                    element.rebuild();
                    built++;
                }
            }
        }
        if (!dirty.isEmpty()) {
            LOG.warn(
                    "giving up after {} rebuild passes with {} element(s) still dirty:"
                            + " a build is calling setState on every pass",
                    MAX_PASSES,
                    dirty.size());
            dirty.clear();
        }
        return built;
    }

    /// Describes this tree's root again, keeping the elements under it.
    ///
    /// What a **popup whose content changed while it was open** needs. A popup is
    /// an element tree of its own with its own build schedule, so a `setState`
    /// in the widget that opened it reaches that widget's tree and nothing in the
    /// window the popup is drawn in. Closing the popup and opening another would
    /// flicker and lose the keyboard's place; this re-describes it in place.
    ///
    /// Reconciliation from the root down, exactly as a rebuild anywhere else: the
    /// elements, their state and their focus survive, and only what the new
    /// description changed is rebuilt.
    ///
    /// @param root the new description, which must be the same kind of widget as
    ///             the old one; a different type is a different tree, and
    ///             replacing one wholesale is [#unmount] and a new tree
    /// @throws IllegalArgumentException if it is not
    public void update(Widget root) {
        Objects.requireNonNull(root, "root");
        if (!this.root.canUpdateTo(root)) {
            throw new IllegalArgumentException(
                    "a tree rooted at " + this.root.widget().getClass().getSimpleName()
                            + " cannot be re-described as a " + root.getClass().getSimpleName()
                            + "; that is a different tree, not a new description of this one");
        }
        this.root.update(root);
    }

    /// Whether [#update] takes `root`: a widget of the same type and key as the
    /// root now.
    public boolean canUpdateTo(Widget root) {
        return this.root.canUpdateTo(Objects.requireNonNull(root, "root"));
    }

    /// Describes the tree again with `root`: [#update] when it is the same kind
    /// of widget as the root now, and otherwise [#replace].
    ///
    /// What a popup needs whose content can change shape. A list that outgrows
    /// the screen is shown inside a viewport, and one that shrinks again is
    /// shown bare, so the next description is not always the same type as the
    /// last.
    public void describe(Widget root) {
        Objects.requireNonNull(root, "root");
        if (this.root.canUpdateTo(root)) {
            this.root.update(root);
        } else {
            replace(root);
        }
    }

    /// Replaces the whole tree with one built from `root`: every state under the
    /// old root is disposed, and the new one is built at once. Settings held by
    /// the tree itself (the window, the element it was opened from) are kept.
    public void replace(Widget root) {
        Objects.requireNonNull(root, "root");
        this.root.unmount();
        dirty.clear();
        this.root = new Element(this, null, root);
        this.root.rebuild();
    }

    /// Tears the tree down, disposing every state.
    public void unmount() {
        root.unmount();
        dirty.clear();
    }

    void markDirty(Element element) {
        // The listener fires on the transition into dirty, not on every mark: a
        // handler calling `setState` ten times asks for one frame, which is the
        // same coalescing `flush` does one level down.
        var wasClean = dirty.isEmpty();
        dirty.add(element);
        if (wasClean && onDirty != null) {
            onDirty.run();
        }
    }

    /// Told when this tree goes from clean to dirty; see [#onDirty].
    private @Nullable Runnable onDirty;

    /// Asks `listener` for a frame whenever a `setState` lands on a clean tree.
    ///
    /// **Without this a `setState` reaches nothing.** The frame loop is idle when
    /// nothing is animating, and input handlers do not paint, so a widget that
    /// changed its own state would sit there until some *unrelated* event caused
    /// a frame, and then show the change one interaction late.
    ///
    /// The window sets this. It is a single listener rather than a list because
    /// there is exactly one thing that can paint a tree, and a second one would
    /// mean two windows drawing one element tree.
    ///
    /// Read more:
    /// [The frame loop](https://goldberry.dev/docs/performance/index.html#the-frame-loop).
    public void onDirty(Runnable listener) {
        this.onDirty = listener;
    }

    void forget(Element element) {
        dirty.remove(element);
    }

    /// How many [StyleScope] nodes are mounted in this tree, so that an element
    /// asked for its scopes in a tree with none answers without walking up.
    private int scopes;

    void scopeMounted() {
        scopes++;
    }

    void scopeUnmounted() {
        scopes--;
    }

    /// Whether any [StyleScope] is mounted here.
    boolean hasScopes() {
        return scopes > 0;
    }
}
