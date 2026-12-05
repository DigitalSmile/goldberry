package dev.goldberry.widget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Subscription;
import dev.goldberry.css.ComputedStyle;
import dev.goldberry.css.StyleElement;
import dev.goldberry.css.cascade.ScopedRules;
import dev.goldberry.css.cascade.StyleResolver;
import dev.goldberry.css.container.QueryContainer;
import dev.goldberry.css.select.PseudoElement;
import dev.goldberry.css.select.Selector;
import dev.goldberry.css.select.SiblingPosition;
import dev.goldberry.input.select.TextSelection;
import dev.goldberry.layout.Display;
import dev.goldberry.layout.Presence;
import dev.goldberry.motion.Animations;
import dev.goldberry.stats.FrameStats;
import dev.goldberry.widget.style.StyleScope;
import dev.goldberry.widget.style.Styled;

/// The persistent node a [Widget] is turned into: the second of the toolkit's
/// three trees, between the widgets an application describes and the boxes the
/// renderer paints.
///
/// A widget is thrown away and rebuilt constantly. An element is not: it is
/// created when a widget first appears at a position, updated when a compatible
/// widget appears there next time, and unmounted only when one does not. That
/// persistence is what gives a node identity for state, focus, semantics and
/// animation to hang off.
///
/// An application rarely holds one directly. It meets the element as the
/// [BuildContext] handed to `build`, and asks it for an ancestor widget or
/// state, a design token, or the host.
///
/// It is also what makes CSS work. `Element` implements [StyleElement]: the
/// cascade asks it for its type, classes and ancestors, and gets answers that
/// survive a rebuild — so `:hover` on a node does not evaporate because its
/// parent re-described it. The style the cascade resolves is cached here too,
/// keyed by identity on the resolver and on the parent's style, so a frame in
/// which nothing changed resolves nothing.
///
/// Read more:
/// [The three shapes](https://goldberry.dev/docs/guide/writing-a-widget.html#the-three-shapes).
public final class Element implements BuildContext, StyleElement {

    private final ElementTree tree;
    private @Nullable Element parent;

    private Widget widget;
    private @Nullable State<?> state;
    private List<Element> children = List.of();

    private boolean needsBuild = true;
    private boolean mounted = true;

    /// Where this element sits among its parent's children, which is what
    /// `:first-child` and `:nth-child` read. Set by the parent each time it
    /// reconciles its children; a root is the first of one.
    private int indexInParent;

    private int siblingCount = 1;

    /// This element's position among its siblings of its own type, and how
    /// many there are, for `:first-of-type` and the rest.
    private int indexOfType;

    private int typeCount = 1;
    private final Set<Selector.PseudoClass> states = new LinkedHashSet<>();

    /// Live for as long as this element describes a widget with a [Widget#binding].
    private @Nullable Subscription binding;

    /// This node's running transitions, created the first time it is styled.
    ///
    /// On the **element** for the same reason state and the pseudo-classes are:
    /// a widget is rebuilt constantly and could remember nothing, so a transition
    /// held by one would restart on every `setState` and never finish. Held here,
    /// it survives every rebuild that keeps this element and dies with the
    /// element itself — which is exactly the lifetime an animation should have,
    /// because one that outlived its node would be animating something nobody can
    /// see.
    ///
    /// Lazily created: most nodes never animate, and an `Animations` per element
    /// per frame for a static tree is an allocation for nothing.
    private @Nullable Animations animations;

    // --- the style cache ---------------------------------------------------
    //
    // The frame loop resolves styles for invalidated nodes only. Without this
    // cache it would resolve *every* node every frame: selector matching,
    // right-to-left with backtracking, against every rule in every stylesheet,
    // plus a walk to the root per node to collect custom properties. With layout
    // retained, that was 135 us of a 148 us frame -- the largest single term by
    // a wide margin.

    /// What the cascade last resolved for this node, or null if it must be asked
    /// again.
    private @Nullable ComputedStyle style;

    /// The content box this element was last laid out at, when it is a query
    /// container; NaN before it has been. What `@container` below it reads.
    private double containerWidth = Double.NaN;

    private double containerHeight = Double.NaN;

    /// The resolver that produced [#style].
    ///
    /// Compared by identity, which is what makes a theme swap or a hot reload
    /// invalidate everything for free: an application builds a new renderer over
    /// the new stylesheets, and every cached style was resolved by the old one.
    private @Nullable StyleResolver styleResolver;

    /// The inherited style [#style] was resolved against.
    ///
    /// Also identity. Because a parent's style is cached too, an unchanged parent
    /// hands down the *same instance* every frame — so a parent that did change
    /// hands down a different one and its children re-resolve without anything
    /// having to tell them to. That is inheritance invalidating itself.
    private @Nullable ComputedStyle styleInherited;

    /// The style the cascade last resolved for this node, or null before one:
    /// what a descendant asks about an ancestor already rendered this frame.
    @Nullable
    ComputedStyle lastStyle() {
        return style;
    }

    /// The style the cascade resolved for this node last frame, if it is still
    /// good for `resolver` and `inherited`. Null means ask again.
    @Nullable
    ComputedStyle cachedStyle(StyleResolver resolver, @Nullable ComputedStyle inherited) {
        return styleResolver == resolver && styleInherited == inherited ? style : null;
    }

    // --- the custom-property cache -----------------------------------------
    //
    // The same scheme as the style cache above, one level down: a node's custom
    // properties are its parent's plus its own, so they are keyed on the parent's
    // map by identity and an unchanged parent keeps every entry below it valid.
    // Without it, resolving one node ran a full cascade at every level between it
    // and the root -- eleven of them at the showcase's depth, and the largest
    // term left in a frame.

    private java.util.@Nullable Map<String, java.util.List<dev.goldberry.css.parse.Token>> customProperties;

    private @Nullable StyleResolver customPropertiesResolver;

    private java.util.@Nullable Map<String, java.util.List<dev.goldberry.css.parse.Token>> customPropertiesInherited;

    @Override
    public java.util.@Nullable Map<String, java.util.List<dev.goldberry.css.parse.Token>> cachedCustomProperties(
            StyleResolver resolver, java.util.Map<String, java.util.List<dev.goldberry.css.parse.Token>> inherited) {
        return customPropertiesResolver == resolver && customPropertiesInherited == inherited ? customProperties : null;
    }

    @Override
    public void cacheCustomProperties(
            StyleResolver resolver,
            java.util.Map<String, java.util.List<dev.goldberry.css.parse.Token>> inherited,
            java.util.Map<String, java.util.List<dev.goldberry.css.parse.Token>> resolved) {
        this.customPropertiesResolver = resolver;
        this.customPropertiesInherited = inherited;
        this.customProperties = resolved;
    }

    /// Whether the style this node last resolved says `display: none`.
    ///
    /// The router asks, walking up as it does for a hidden widget, so that
    /// nothing under a node a stylesheet took out can take the focus.
    public boolean isDisplayNone() {
        return presence.display() == Display.NONE;
    }

    /// Whether the style this node last resolved says `visibility: hidden`.
    ///
    /// Not walked up: visibility inherits, so a node under a hidden one is
    /// hidden by its own style unless it said `visible`, and then it may take
    /// the focus.
    public boolean isInvisible() {
        return !presence.isVisible();
    }

    /// The presence of the style this node last resolved, kept when the style
    /// itself is invalidated.
    ///
    /// The router asks [#isDisplayNone] and [#isInvisible] between frames, and
    /// a pseudo-class it sets in the meantime, `:focus-within` on every
    /// ancestor of what it just focused, throws those ancestors' styles away
    /// until the next frame. The answer has to outlive that: a second Tab in
    /// the same frame must not land on a hidden panel because its style is
    /// being recomputed.
    private Presence presence = Presence.NORMAL;

    void cacheStyle(StyleResolver resolver, @Nullable ComputedStyle inherited, ComputedStyle resolved) {
        this.styleResolver = resolver;
        this.styleInherited = inherited;
        this.style = resolved;
        this.presence = resolved.presence();
    }

    /// What this node last handed its children, kept so that an equal style can
    /// be handed down as the **same instance**. See [#stableStyle].
    private @Nullable ComputedStyle handedDown;

    /// `candidate`, or the identical style this node handed down last frame.
    ///
    /// The other half of "inheritance invalidates itself", and without it that
    /// scheme has a hole big enough to disable the whole cache. A child's entry
    /// is keyed on its parent's style **by identity**, and the style a parent
    /// hands down is not the one it cached: [Styled#restyle] runs afterwards, and
    /// a widget that writes an inline value returns a fresh `ComputedStyle` on
    /// every frame whether or not anything in it moved. `ScrollContent` does
    /// exactly that — `resolved.flexShrink(0)`, unconditionally — so without this
    /// every node inside a `scroll` would re-resolve on every frame, and in the
    /// showcase that is every node on the screen.
    ///
    /// A value comparison against one instance, which is a flat record `equals`
    /// — against a re-resolve that costs two orders of magnitude more.
    /// **Compared on the inherited half only.** What this returns is a *cache
    /// key for children* and nothing else — the node paints with the style it
    /// actually resolved — so two candidates that agree on `color` and
    /// `typography` are indistinguishable to everything that reads it. A
    /// whole-record `equals` would also compare the **transform**, which nothing
    /// inherits and which a `scroll` moves on every frame of a gesture: every
    /// node inside a scrolling viewport would re-resolve for a change no child
    /// could see.
    ///
    /// @param whole compare the whole style rather than its inherited half:
    ///              asked when a sheet writes `inherit` on a property that does
    ///              not inherit, so that a child reads every property it may
    ///              copy at its current value
    ComputedStyle stableStyle(ComputedStyle candidate, boolean whole) {
        if (handedDown != null && (whole ? handedDown.equals(candidate) : handedDown.inheritsSameAs(candidate))) {
            return handedDown;
        }
        handedDown = candidate;
        return candidate;
    }

    /// The tree this element belongs to — for the frame trace, which counts on
    /// the tree because a count is about the frame and not about a node.
    ElementTree tree() {
        return tree;
    }

    /// How many elements are under this one, this one included — for the trace,
    /// which reports a subtree walk by what it cost.
    private int subtreeSize() {
        var total = 1;
        for (var child : children) {
            total += child.subtreeSize();
        }
        return total;
    }

    /// The classes this node's widget computed from the frame — see
    /// [Styled#classes(FrameStats)].
    private Set<String> frameClasses = Set.of();

    /// Told by the renderer, before the cascade is asked.
    ///
    /// Invalidates this node's own style when it changes, and **only** this
    /// node's: a class the widget computed from the frame is on this element, and
    /// a rule reading it through a descendant combinator would be a stylesheet
    /// colouring one node by another's frame timings, which is not a thing
    /// anybody should be able to write.
    void frameClasses(Set<String> classes) {
        if (!frameClasses.equals(classes)) {
            frameClasses = Set.copyOf(classes);
            invalidateOwnStyle();
            restyleReaders(tree.styleResolver());
        }
    }

    /// Throws away **this node's** cached style and nothing else.
    ///
    /// The narrow half of [#invalidateStyle], for the caller that has asked
    /// whether the subtree can be affected and been told no.
    private void invalidateOwnStyle() {
        if (FrameTrace.ENABLED && style != null) {
            tree.trace().countInvalidation();
        }
        style = null;
        styleResolver = null;
        styleInherited = null;
        // The custom properties go with it: what invalidates a style is a change
        // in what matches this node, and a `--gb-*` declaration is matched by the
        // same rules as everything else.
        customProperties = null;
        customPropertiesResolver = null;
        customPropertiesInherited = null;
    }

    /// Throws away this node's cached style **and its whole subtree's**.
    ///
    /// The subtree, not just this node, and that is the load-bearing part. A
    /// descendant combinator means a node's own match depends on an ancestor's
    /// state: `checkbox:hover check-indicator { border-color: … }` restyles the
    /// *indicator* when the checkbox is hovered, and the checkbox's own resolved
    /// style may not change at all — so the inherited-identity check above would
    /// not catch it and the indicator would keep a stale style forever.
    ///
    /// Conservative on purpose. Working out which descendants a rule could reach
    /// is real machinery, and this walk is pointer-chasing against a cascade pass
    /// that costs hundreds of times more.
    /// Throws away the styles of everything below this element, keeping its
    /// own: what a query container whose size changed does to what its
    /// `@container` rules and container units reach.
    public void invalidateStyleBelow() {
        for (var child : children) {
            child.invalidateStyle();
        }
    }

    void invalidateStyle() {
        if (FrameTrace.ENABLED && style != null) {
            tree.trace().countInvalidation();
        }
        // Not short-circuited on `style == null`: a composition node never caches
        // one -- the renderer passes its ancestor's straight through -- so a null
        // here says nothing about the subtree below it.
        style = null;
        styleResolver = null;
        styleInherited = null;
        customProperties = null;
        customPropertiesResolver = null;
        customPropertiesInherited = null;
        // Deliberately **not** cleared. `handedDown` is not a cache of this
        // node's answer -- it is the identity its children are keyed on, and
        // dropping it would make every descendant re-resolve after any
        // invalidation that changed nothing they can see. It is compared by
        // value, so a stale one that no longer matches is simply replaced.
        for (var child : children) {
            child.invalidateStyle();
        }
    }

    Element(ElementTree tree, @Nullable Element parent, Widget widget) {
        this.tree = tree;
        this.parent = parent;
        this.widget = widget;
        if (widget instanceof StyleScope) {
            tree.scopeMounted();
        }
        if (widget instanceof Widget.Stateful stateful) {
            this.state = stateful.createState();
            this.state.mount(this, widget);
        }
        subscribeToBinding(null);
    }

    /// The widget currently describing this element.
    public Widget widget() {
        return widget;
    }

    /// This element's state, if its widget is stateful.
    public Optional<State<?>> state() {
        return Optional.ofNullable(state);
    }

    @Override
    public List<Element> children() {
        return children;
    }

    /// Whether the element is mounted in its widget tree.
    public boolean isMounted() {
        return mounted;
    }

    /// Whether this element is waiting to be rebuilt.
    public boolean needsBuild() {
        return needsBuild;
    }

    /// Marks this element as needing a rebuild.
    ///
    /// Does **not** rebuild. The tree collects dirty elements and rebuilds them
    /// once per frame, so ten `setState` calls in one handler cost one build.
    public void markNeedsBuild() {
        if (!mounted || needsBuild) {
            return;
        }
        needsBuild = true;
        tree.markDirty(this);
    }

    // --- reconciliation ----------------------------------------------------

    /// Whether `next` can update this element in place, or whether the element
    /// has to be replaced.
    ///
    /// Type and key, and nothing else: that is what the reconciler diffs on.
    /// A different type means a different kind of node; a different key means the
    /// author said these are different things even though they look alike.
    boolean canUpdateTo(Widget next) {
        return widget.getClass() == next.getClass() && Objects.equals(widget.key(), next.key());
    }

    /// Replaces this element's widget, if it can, and rebuilds.
    ///
    /// ## The three guards
    ///
    /// This is the path every rebuild cascades down, so what it does *per node*
    /// is multiplied by the size of the subtree. A `scroll` moving by one notch
    /// re-describes exactly two nodes — the viewport and the content box, whose
    /// offset changed — and without the guards below every element under them
    /// would be invalidated and re-resolved for a transform none of them can see:
    /// on a sheet of a few thousand icons, tens of milliseconds of cascade per
    /// notch.
    void update(Widget next) {
        var previous = widget;
        if (next == previous) {
            // **The same description, not merely an equal one.** A parent that
            // rebuilt for its own reason hands its children back the very objects
            // it was holding, and a widget is a value: the same instance
            // describes the same node with the same children, so there is nothing
            // to invalidate, nothing to re-describe, and nothing below this to
            // walk. That is what makes a viewport cost the nodes that moved
            // rather than the nodes it contains.
            //
            // A rebuild this element's own state asked for is still owed —
            // `markNeedsBuild` put it in the tree's dirty set and this is not the
            // reason it is there.
            if (needsBuild) {
                rebuild();
            }
            return;
        }
        widget = next;
        // A new widget can carry different classes or a different id, so what
        // selectors match this node -- and, through descendant combinators, what
        // matches anything under it -- may have changed.
        //
        // **Which is a question about three fields, and only three.** A selector
        // reaches a descendant through `type`, `id` and `classes` and through
        // nothing else -- `hasState` lives on the element and survives a rebuild,
        // and `parent` cannot change here. So a re-description that leaves all
        // three alone cannot change what matches anything below, and the subtree
        // keeps its styles; what it *can* change is this node's own resolved
        // style, because `Styled.restyle` reads the widget. That is what
        // `invalidateOwnStyle` is for: this caller has asked whether the subtree
        // can be affected and been told no.
        //
        // The inherited half needs nothing here: a child's cache is keyed on what
        // its parent handed down, so a node whose own style really did change
        // hands down a different instance and its children re-resolve because of
        // it -- see [#stableStyle].
        if (matchesDiffer(previous, next)) {
            invalidateStyle();
            var resolver = tree.styleResolver();
            if (resolver != null) {
                // Its siblings are restyled by the parent's `position`, which
                // follows; what is above it is not.
                restyleHasAnchors(resolver, false);
            }
        } else if (restyleDiffers(previous, next)) {
            // Selectors match the same, so the *cascade* produced the same thing;
            // what is left is `Styled.restyle`, which reads the widget and is the
            // one way a re-description can change a style it still matches the
            // same rules for.
            invalidateOwnStyle();
        }
        // ...and otherwise nothing about this node's style can have changed, so
        // it keeps it. **The common case, and the one that costs.** A virtualized
        // list re-describes its whole window every time that window moves by a
        // row, and two of the three widgets in a row are a plain `Styled` that
        // computes nothing: a cascade at ~35 µs a node, over 295 nodes, is 10 ms
        // of frame spent re-deriving styles that could not have moved.

        subscribeToBinding(previous);
        if (state != null) {
            state.update(next);
        }
        rebuild();
    }

    /// Whether [Styled#restyle] writes something different into this node's
    /// style for `next` than it did for `previous`.
    ///
    /// Asked of the two widgets themselves, over the style the cascade last
    /// resolved here, which is exactly what the renderer hands `restyle`. A
    /// widget that does not override it answers with that very instance, so
    /// for almost every node this is two calls that return their argument and
    /// the style survives the rebuild. One that does override it is compared
    /// by value, which is a flat record `equals` against a re-resolve that
    /// costs two orders of magnitude more.
    ///
    /// Asked rather than looked up: whether a class overrides a method is a
    /// question for reflection, and reflection on every widget class is what a
    /// native image's tracing agent records and an image build then has to be
    /// told about, for the toolkit's widgets and an application's alike.
    ///
    /// A widget that is not [Styled] has no style of its own at all; the
    /// renderer passes its ancestor's straight through. A node with nothing
    /// cached is re-resolving anyway.
    private boolean restyleDiffers(Widget previous, Widget next) {
        var cascade = style;
        if (cascade == null || !(next instanceof Styled is)) {
            return false;
        }
        var now = is.restyle(cascade);
        var before = previous instanceof Styled was ? was.restyle(cascade) : cascade;
        return now != before && !now.equals(before);
    }

    /// Whether re-describing a node as `next` instead of `previous` could change
    /// what a selector matches — here or anywhere under it.
    ///
    /// The three questions [StyleElement] lets a selector ask about a node, taken
    /// from the widget. [Element#classes()] merges [#frameClasses] on top of
    /// these, and those are the element's rather than the widget's: they change
    /// through [#frameClasses(Set)], which invalidates on its own and
    /// deliberately does not recurse.
    ///
    /// Conservative in the safe direction — a widget whose `cssType` varied by
    /// instance, or whose `classes` returned an equal-but-unordered set, is
    /// reported as different and pays the walk it used to pay unconditionally.
    private static boolean matchesDiffer(Widget previous, Widget next) {
        // A scope's rules reach every node below it, so different rules are a
        // different match for the whole subtree, as different classes are.
        if (previous instanceof StyleScope before && next instanceof StyleScope after) {
            return !before.rules().equals(after.rules());
        }
        var before = previous instanceof Styled styled ? styled : null;
        var after = next instanceof Styled styled ? styled : null;
        if (before == null || after == null) {
            // A widget that is not `Styled` has no type, no id and no classes,
            // and `canUpdateTo` has already established that these two are the
            // same class -- so this is both of them or neither.
            return before != after;
        }
        return !Objects.equals(before.cssType(), after.cssType())
                || !Objects.equals(before.id(), after.id())
                || before.pseudoElement() != after.pseudoElement()
                || !before.classes().equals(after.classes());
    }

    /// Follows the widget's [Widget#binding] — what `bind=` in markup sets up.
    ///
    /// The subscription belongs to the element rather than to the widget, because
    /// the widget is a value that is thrown away and rebuilt while the element is
    /// what persists. An element that re-subscribed on every rebuild
    /// would accumulate one listener per frame; one that never re-subscribed would
    /// keep listening to the property a *previous* widget named.
    ///
    /// Identity, not equality: two properties holding the same value are two
    /// places a value can change.
    ///
    /// @param previous the widget being replaced, or null when mounting
    private void subscribeToBinding(@Nullable Widget previous) {
        var property = widget.binding();
        if (previous != null && previous.binding() == property) {
            return;
        }
        if (binding != null) {
            binding.close();
            binding = null;
        }
        if (property != null) {
            // markNeedsBuild rather than an immediate rebuild, for the reason
            // setState defers: a property that several widgets watch would
            // otherwise rebuild each of them separately, mid-change.
            binding = property.subscribe(_ -> markNeedsBuild());
        }
    }

    /// Rebuilds this element's subtree from its widget.
    void rebuild() {
        if (FrameTrace.ENABLED) {
            tree.trace().countBuild();
        }
        needsBuild = false;
        var described = describe();
        var before = children;
        children = reconcile(children, described);
        position(children);
        var resolver = tree.styleResolver();
        if (resolver != null && resolver.hasMatters() && !sameElements(before, children)) {
            restyleHasAnchors(resolver, true);
        }
    }

    /// Whether two child lists hold the same elements in the same order.
    private static boolean sameElements(List<Element> before, List<Element> after) {
        if (before.size() != after.size()) {
            return false;
        }
        for (var i = 0; i < before.size(); i++) {
            if (before.get(i) != after.get(i)) {
                return false;
            }
        }
        return true;
    }

    /// Tells each child where it now sits, and throws away the styles of the
    /// children whose structural pseudo-classes now say something different.
    ///
    /// **Only those.** A child whose index and sibling count are unchanged is
    /// untouched, and so is one whose position moved in a way no rule in the
    /// sheets can see: under sheets with no `:first-child` or `:nth-child`,
    /// which is the toolkit's own, nothing here invalidates anything, and a list
    /// that grows at the end under `:first-child` rules invalidates nobody. The
    /// resolver answers both questions from an index built once per sheet set.
    ///
    /// A child's subtree goes with it only when some rule reads a position in
    /// an ancestor compound, `:first-child text` say, by
    /// [StyleResolver#positionReachesDescendants]. With no resolver yet, before
    /// the first frame, every moved child is invalidated whole, which is free:
    /// nothing has been styled.
    private void position(List<Element> next) {
        var count = next.size();
        var resolver = tree.styleResolver();
        // Counted by type first, since a child's count of its own type is known
        // only once every sibling has been seen. A null type is a type: the
        // untyped siblings count among themselves.
        var ofType = new HashMap<@Nullable String, Integer>();
        var typeIndex = new int[count];
        for (var i = 0; i < count; i++) {
            var seen = ofType.getOrDefault(next.get(i).type(), 0);
            typeIndex[i] = seen;
            ofType.put(next.get(i).type(), seen + 1);
        }
        // A rule that counts siblings through a filter, `:nth-child(2 of
        // .done)`, can change its answer when a sibling's classes do, with no
        // index moving: under one, every child of a rebuilt parent is
        // restyled.
        var siblingsMatter = resolver != null && resolver.siblingsMatter();
        for (var i = 0; i < count; i++) {
            var child = next.get(i);
            var before =
                    new SiblingPosition(child.indexInParent, child.siblingCount, child.indexOfType, child.typeCount);
            var after = new SiblingPosition(i, count, typeIndex[i], ofType.getOrDefault(child.type(), 1));
            if (before.equals(after) && !siblingsMatter) {
                continue;
            }
            child.indexInParent = i;
            child.siblingCount = count;
            child.indexOfType = after.indexOfType();
            child.typeCount = after.typeCount();
            if (resolver == null) {
                child.invalidateStyle();
            } else if (resolver.positionMatters(before, after)) {
                if (resolver.positionReachesDescendants(child.type())) {
                    child.invalidateStyle();
                } else {
                    child.invalidateOwnStyle();
                }
            }
        }
    }

    /// What this element's widget says its children should be.
    ///
    /// The one place the three widget shapes differ, and the reason [Widget] is
    /// three interfaces rather than one with a nullable method.
    private List<Widget> describe() {
        return switch (widget) {
            case Widget.Stateful _ ->
                List.of(Objects.requireNonNull(state, "a stateful widget's element creates its state when it is made")
                        .build(this));
            case Widget.Stateless stateless -> List.of(stateless.build(this));
            case Widget.Leaf leaf -> leaf.children();
            default ->
                throw new IllegalStateException(
                        widget.getClass().getName() + " implements Widget but none of its three shapes");
        };
    }

    /// Matches existing children against new descriptions.
    ///
    /// Keyed children are matched by key wherever they moved to; unkeyed ones by
    /// position. That split is what makes a reordered list keep its state while
    /// an ordinary list stays cheap — and why the documentation on [Widget#key()]
    /// tells authors to key list items.
    private List<Element> reconcile(List<Element> existing, List<Widget> descriptions) {
        var byKey = new java.util.HashMap<Object, Element>();
        for (var child : existing) {
            var key = child.widget.key();
            if (key != null) {
                byKey.put(key, child);
            }
        }

        var reused = new java.util.IdentityHashMap<Element, Boolean>();
        var next = new ArrayList<Element>(descriptions.size());

        for (var i = 0; i < descriptions.size(); i++) {
            var description = descriptions.get(i);
            Element match = null;

            if (description.key() != null) {
                var candidate = byKey.get(description.key());
                if (candidate != null && candidate.canUpdateTo(description) && !reused.containsKey(candidate)) {
                    match = candidate;
                }
            } else if (i < existing.size()) {
                var candidate = existing.get(i);
                // An unkeyed description must not steal an element that a key
                // claimed, or a reorder would silently swap two nodes' state.
                if (candidate.widget.key() == null
                        && candidate.canUpdateTo(description)
                        && !reused.containsKey(candidate)) {
                    match = candidate;
                }
            }

            if (match != null) {
                reused.put(match, Boolean.TRUE);
                match.parent = this;
                match.update(description);
                next.add(match);
            } else {
                var created = new Element(tree, this, description);
                created.rebuild();
                next.add(created);
            }
        }

        for (var child : existing) {
            if (!reused.containsKey(child)) {
                child.unmount();
            }
        }
        return List.copyOf(next);
    }

    void unmount() {
        if (!mounted) {
            return;
        }
        mounted = false;
        // Depth first, so a child's dispose() still sees a live parent chain.
        children.forEach(Element::unmount);
        children = List.of();
        if (binding != null) {
            // Before the state's dispose(), and unconditionally: a property
            // outlives the tree it was bound into -- it is the application's --
            // and a listener left on it would keep this whole subtree alive and
            // rebuild something nobody can see.
            binding.close();
            binding = null;
        }
        if (state != null) {
            state.unmount();
        }
        if (widget instanceof StyleScope) {
            tree.scopeUnmounted();
        }
        tree.forget(this);
    }

    // --- BuildContext ------------------------------------------------------

    @Override
    public <T extends Widget> Optional<T> findAncestor(Class<T> type) {
        Objects.requireNonNull(type, "type");
        for (var current = parent; current != null; current = current.parent) {
            if (type.isInstance(current.widget)) {
                return Optional.of(type.cast(current.widget));
            }
        }
        return Optional.empty();
    }

    @Override
    public <S extends State<?>> Optional<S> findAncestorState(Class<S> type) {
        Objects.requireNonNull(type, "type");
        for (var current = parent; current != null; current = current.parent) {
            if (type.isInstance(current.state)) {
                return Optional.of(type.cast(current.state));
            }
        }
        return Optional.empty();
    }

    /// The selection of plain text in this element's tree: what a press on a
    /// box under `user-select: text` starts. See [TextSelection].
    public TextSelection<Element> textSelection() {
        return tree.textSelection();
    }

    @Override
    public Optional<dev.goldberry.Host> host() {
        return tree.host();
    }

    /// [BuildContext#token]'s implementation.
    ///
    /// `Element` is already a [StyleElement], so the resolver can answer about
    /// *this* node with nothing constructed — which is the whole reason this is
    /// three lines rather than a mechanism.
    @Override
    public double token(String name, double fallback) {
        java.util.Objects.requireNonNull(name, "name");
        var resolver = tree.styleResolver();
        if (resolver == null) {
            return fallback;
        }
        var resolved = resolver.customProperty(this, name);
        if (resolved == null) {
            return fallback;
        }
        // A percentage is of something, and a build has no containing block in
        // hand to be a percentage of -- `Paints.Context.length`'s rule exactly.
        return dev.goldberry.css.value.CssLength.parse(resolved, dev.goldberry.css.value.CssLength.Context.DEFAULT)
                        instanceof dev.goldberry.layout.Length.Points points
                ? points.value()
                : fallback;
    }

    /// [BuildContext#duration]'s implementation — [#token]'s, with the cascade's
    /// own duration parser where its length parser is.
    @Override
    public double duration(String name, double fallbackMillis) {
        java.util.Objects.requireNonNull(name, "name");
        var resolver = tree.styleResolver();
        if (resolver == null) {
            return fallbackMillis;
        }
        var resolved = resolver.customProperty(this, name);
        if (resolved == null) {
            return fallbackMillis;
        }
        return dev.goldberry.css.ComputedStyle.durationMillis(resolved).orElse(fallbackMillis);
    }

    @Override
    public int depth() {
        var depth = 0;
        for (var current = parent; current != null; current = current.parent) {
            depth++;
        }
        return depth;
    }

    // --- StyleElement ------------------------------------------------------

    /// The CSS type name for this element's widget, or **null** for a widget
    /// that is not [Styled].
    ///
    /// Taken from the widget rather than stored, so `row` in a stylesheet and
    /// `row` in KDL and `Row` in Java are one name in one place.
    ///
    /// Null rather than a derived name is the important half. Deriving one for
    /// every widget would put every private composition class into the cascade
    /// as a selectable type — so an application refactoring `Wrapper` into
    /// `Shell` would break a stylesheet that never named either, and a toolkit
    /// internal would be styleable by accident.
    @Override
    public @Nullable String type() {
        return widget instanceof Styled css ? css.cssType() : null;
    }

    @Override
    public @Nullable String id() {
        return widget instanceof Styled css ? css.id() : null;
    }

    @Override
    public @Nullable QueryContainer queryContainer() {
        var own = style;
        if (own == null || Double.isNaN(containerWidth)) {
            return null;
        }
        var containment = own.presence().containment();
        return containment.isContainer()
                ? new QueryContainer(containment.type(), containment.names(), containerWidth, containerHeight)
                : null;
    }

    /// Whether this element's resolved style makes it a query container.
    public boolean isQueryContainer() {
        var own = style;
        return own != null && own.presence().containment().isContainer();
    }

    /// Records the content box this element was laid out at, as a query
    /// container, and answers whether it differs from the one its descendants'
    /// styles were resolved against.
    public boolean laidOutAs(double width, double height) {
        if (Double.compare(width, containerWidth) == 0 && Double.compare(height, containerHeight) == 0) {
            return false;
        }
        containerWidth = width;
        containerHeight = height;
        return true;
    }

    @Override
    public @Nullable PseudoElement pseudoElement() {
        return widget instanceof Styled css ? css.pseudoElement() : null;
    }

    @Override
    public Set<String> classes() {
        var own = widget instanceof Styled css ? css.classes() : Set.<String>of();
        if (frameClasses.isEmpty()) {
            return own;
        }
        var all = new LinkedHashSet<>(own);
        all.addAll(frameClasses);
        return all;
    }

    /// The nearest ancestor that the cascade should see.
    ///
    /// Every element is a style element here, including the ones a
    /// [Widget.Stateless] introduces purely to compose. That is deliberate and
    /// documented rather than filtered: a composition wrapper with no CSS type
    /// matches no type selector and carries no classes, so it is invisible to
    /// every selector except a descendant combinator — which is exactly the
    /// behaviour HTML has for a `<div>` nobody styled.
    @Override
    public @Nullable StyleElement parent() {
        return parent;
    }

    /// [#parent()], except at the root of a popup's tree, which steps to the
    /// element the popup was opened from — unless that element has since left
    /// its own tree, when there is nowhere to step.
    @Override
    public @Nullable StyleElement selectorParent() {
        if (parent != null) {
            return parent;
        }
        var opener = tree.openedFrom();
        return opener instanceof Element element && !element.isMounted() ? null : opener;
    }

    /// This node's running transitions, created on first use.
    ///
    /// Package-private: `WidgetRenderer` is the only caller, because starting a
    /// transition means diffing a style the cascade just produced against the one
    /// it produced last frame, and the renderer is the only thing that has both.
    Animations animations() {
        if (animations == null) {
            animations = new Animations();
        }
        return animations;
    }

    /// Whether this element has been styled by a render yet — the question
    /// `@starting-style` asks, since its rules apply to an element's **first**
    /// style and to no later one.
    private boolean styled;

    /// Notes that this element has been styled, and says whether this was the
    /// first time.
    ///
    /// Held on the element for the reason every animation state is: a widget is
    /// rebuilt constantly, and an element that survives a rebuild has not
    /// entered again.
    boolean firstStyled() {
        if (styled) {
            return false;
        }
        styled = true;
        return true;
    }

    /// Whether this node is animating — read without creating the state, so
    /// asking does not allocate.
    boolean isAnimating() {
        return animations != null && animations.isAnimating();
    }

    @Override
    public boolean hasState(Selector.PseudoClass state) {
        // The window's, not this node's: every element of an inactive window
        // matches, and the tree holds the one answer.
        if (state == Selector.PseudoClass.WINDOW_INACTIVE) {
            return tree.windowInactive();
        }
        return states.contains(state);
    }

    /// The rules of every [StyleScope] at or above this node, nearest first.
    ///
    /// Answered without walking in a tree that mounts no scope, which is every
    /// tree that shows no styled document.
    @Override
    public List<ScopedRules> scopes() {
        if (!tree.hasScopes()) {
            return List.of();
        }
        List<ScopedRules> found = null;
        for (var current = this; current != null; current = current.parent) {
            if (current.widget instanceof StyleScope scope && !scope.rules().isEmpty()) {
                if (found == null) {
                    found = new ArrayList<>(2);
                }
                found.add(scope.rules());
            }
        }
        return found == null ? List.of() : found;
    }

    /// This element's index among its parent's children — every child, the
    /// composition ones included, which is what the child combinator sees too.
    @Override
    public int indexInParent() {
        return indexInParent;
    }

    @Override
    public int siblingCount() {
        return siblingCount;
    }

    @Override
    public int indexOfType() {
        return indexOfType;
    }

    @Override
    public int typeCount() {
        return typeCount;
    }

    @Override
    public List<Element> siblings() {
        return parent == null ? List.of(this) : parent.children;
    }

    /// Sets or clears a pseudo-class on this element.
    ///
    /// What input will call when the pointer enters a node or focus moves. Kept
    /// on the element rather than on the widget because it must survive a
    /// rebuild: a button does not stop being hovered because its parent
    /// re-described it.
    ///
    /// @return whether this changed anything, so a caller can skip an
    ///         invalidation it does not need
    public boolean setPseudoClass(Selector.PseudoClass pseudoClass, boolean active) {
        Objects.requireNonNull(pseudoClass, "pseudoClass");
        var changed = active ? states.add(pseudoClass) : states.remove(pseudoClass);
        if (changed) {
            // The one hook the style cache needs from input. Every route that can
            // change what a selector matches goes through here -- `:hover` and
            // `:active` from the router, `:focus` from focus traversal,
            // `:disabled`, `:checked` and `:indeterminate` mirrored from the
            // widget by the renderer -- so this is the single place that has to
            // remember to invalidate, rather than six.
            //
            // **The subtree only when a rule can reach it.** A descendant
            // combinator means a node's match can depend on an ancestor's state
            // -- `checkbox:hover check-indicator` -- and assuming that for every
            // state on every node would re-resolve the screen on every click. So
            // the resolver is asked: nothing in any sheet says `column:hover …`,
            // so a click on empty space re-resolves one node instead of the
            // screen.
            var resolver = tree.styleResolver();
            invalidateOwnStyle();
            restyleReaders(resolver);
            if (resolver == null || resolver.reachesDescendants(pseudoClass, type())) {
                if (FrameTrace.ENABLED) {
                    tree.trace()
                            .walked(
                                    type() + ":" + pseudoClass + (resolver == null ? " (no resolver yet)" : ""),
                                    subtreeSize());
                }
                for (var child : children) {
                    child.invalidateStyle();
                }
            }
        }
        return changed;
    }

    /// Restyles the elements that read this one through another: its siblings
    /// under sheets that read siblings (`a + b`, `:nth-child(2 of .a)`), and
    /// the elements above it or before it whose `:has()` may now answer
    /// differently. The caller has invalidated this element's own style.
    ///
    /// With neither kind of selector in the sheets, which is the toolkit's
    /// own, it asks two questions and returns.
    private void restyleReaders(@Nullable StyleResolver resolver) {
        if (resolver == null) {
            return;
        }
        if (resolver.siblingsMatter() && parent != null) {
            // Whether this one matches what a sibling is placed after, or a
            // filter siblings are counted by, may have changed.
            for (var sibling : parent.children) {
                if (sibling != this) {
                    sibling.invalidateAsSibling(resolver);
                }
            }
        }
        restyleHasAnchors(resolver, false);
    }

    /// Restyles the elements whose `:has()` can see a change at this element:
    /// its ancestors, and when an argument starts at a sibling, the siblings
    /// before it and before each ancestor. Each is narrowed by its type through
    /// [StyleResolver#hasReach], so a sheet that writes `card:has(:checked)`
    /// restyles the cards on the way up and nothing else.
    ///
    /// @param childrenChanged whether this element's children were added,
    ///                        removed or reordered, which this element's own
    ///                        `:has()` sees, and its children's `:has(+ x)`
    private void restyleHasAnchors(StyleResolver resolver, boolean childrenChanged) {
        if (!resolver.hasMatters()) {
            return;
        }
        var siblings = resolver.hasLooksAtSiblings();
        if (childrenChanged) {
            restyleAsAnchor(resolver);
            if (siblings) {
                for (var child : children) {
                    child.restyleAsAnchor(resolver);
                }
            }
        }
        for (var node = this; node != null; node = node.parent) {
            if (node != this) {
                node.restyleAsAnchor(resolver);
            }
            if (siblings && node.parent != null) {
                for (var sibling : node.parent.children) {
                    if (sibling == node) {
                        break;
                    }
                    sibling.restyleAsAnchor(resolver);
                }
            }
        }
    }

    /// Throws away what a `:has()` on this element may now answer differently.
    private void restyleAsAnchor(StyleResolver resolver) {
        switch (resolver.hasReach(type())) {
            case NONE -> {}
            case OWN -> invalidateOwnStyle();
            case SUBTREE -> {
                invalidateStyle();
                if (resolver.siblingsMatter() && parent != null) {
                    // `a:has(.x) + b`: what follows it reads it too.
                    var after = false;
                    for (var sibling : parent.children) {
                        if (after) {
                            sibling.invalidateAsSibling(resolver);
                        }
                        after |= sibling == this;
                    }
                }
            }
        }
    }

    /// Throws away this element's style because a sibling changed, with its
    /// subtree when a rule reads its place in an ancestor position.
    private void invalidateAsSibling(StyleResolver resolver) {
        if (resolver.positionReachesDescendants(type())) {
            invalidateStyle();
        } else {
            invalidateOwnStyle();
        }
    }

    @Override
    public String toString() {
        return "<" + type() + (needsBuild ? " dirty" : "") + ">";
    }
}
