package dev.goldberry.markdown.view;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.goldberry.bind.Observable;
import dev.goldberry.markdown.model.Block;
import dev.goldberry.markdown.model.Document;
import dev.goldberry.markdown.model.Heading;
import dev.goldberry.markdown.model.Item;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.controls.option.Option;
import dev.goldberry.widgets.controls.select.Select;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.core.scroll.Scroll;

/// Keeps parsing outside section changes so moving around only mounts new content.
record SectionedMarkdown(MarkdownView view) implements Widget.Stateless {

    private static final int BLOCKS_PER_SECTION = 24;

    @Override
    public @Nullable Observable<?> binding() {
        return view.binding();
    }

    @Override
    public @Nullable Object key() {
        return view.key();
    }

    @Override
    public Widget build(BuildContext context) {
        return new Navigator(view, sections(view.resolved(), view.onTask() != null));
    }

    private static List<Section> sections(Document document, boolean countTasks) {
        var sections = new ArrayList<Section>();
        var occurrences = new HashMap<String, Integer>();
        var blocks = document.blocks();
        var firstTask = 0;
        int from = 0;
        while (from < blocks.size()) {
            int to = from + 1;
            while (to < blocks.size() && to - from < BLOCKS_PER_SECTION && !(blocks.get(to) instanceof Heading)) {
                to++;
            }
            var title = blocks.get(from) instanceof Heading heading ? heading.text() : "";
            var sectionNumber = sections.size() + 1;
            var key = title.isBlank()
                    ? "section-" + sectionNumber
                    : "heading-" + occurrences.merge(title, 1, Integer::sum) + "-" + title;
            var content = new Document(blocks.subList(from, to));
            sections.add(new Section(key, title.isBlank() ? "Section " + sectionNumber : title, content, firstTask));
            if (countTasks) {
                firstTask += tasks(content.blocks());
            }
            from = to;
        }
        return List.copyOf(sections);
    }

    private static int tasks(List<Block> blocks) {
        var pending = new ArrayDeque<>(blocks);
        var count = 0;
        while (!pending.isEmpty()) {
            var block = pending.removeLast();
            if (block instanceof Item item && item.task()) {
                count++;
            }
            for (var child : block.children()) {
                if (child instanceof Block nested) {
                    pending.addLast(nested);
                }
            }
        }
        return count;
    }

    private record Section(String key, String title, Document document, int firstTask) {}

    private record Navigator(MarkdownView view, List<Section> sections) implements Widget.Stateful {

        @Override
        public State<?> createState() {
            return new Navigation();
        }
    }

    private static final class Navigation extends State<Navigator> {

        private @Nullable String current;

        @Override
        public Widget build(BuildContext context) {
            var view = widget().view();
            var sections = widget().sections();
            var classes = new LinkedHashSet<>(view.attributes().classes());
            classes.add("md-sectioned");
            var attributes = view.attributes().classes(classes.toArray(String[]::new));
            if (sections.isEmpty()) {
                return new Column(List.of(), attributes);
            }

            var section = sections.stream()
                    .filter(candidate -> candidate.key().equals(current))
                    .findFirst()
                    .orElseGet(sections::getFirst);
            current = section.key();
            var task = view.onTask();
            var body = new MarkdownView(
                    section.document(),
                    null,
                    view.syntax(),
                    view.onLink(),
                    view.onWikiLink(),
                    view.images(),
                    task == null ? null : index -> task.accept(section.firstTask() + index),
                    Attributes.NONE);
            // A new section begins at its top, with a fresh selection.
            var viewport =
                    new Scroll(body).tabStopOnlyWhenScrollable().withAttributes(Attributes.NONE.key(section.key()));
            if (sections.size() == 1) {
                return new Column(List.of(viewport), attributes);
            }

            var options = sections.stream()
                    .map(candidate -> new Option(candidate.key(), candidate.title()))
                    .toArray(Option[]::new);
            var chooserAttributes =
                    Attributes.NONE.classes("md-section-chooser").name("Document section");
            if (attributes.id() != null) {
                chooserAttributes = chooserAttributes.id(attributes.id() + "-section");
            }
            var chooser = new Select(current, this::choose, options).withAttributes(chooserAttributes);
            var index = sections.indexOf(section);
            var previous =
                    new Button("Previous", () -> choose(sections.get(index - 1).key())).disabled(index == 0);
            var next = new Button("Next", () -> choose(sections.get(index + 1).key()))
                    .disabled(index == sections.size() - 1);
            var navigation =
                    new Row(List.of(previous, chooser, next), Attributes.NONE.classes("md-section-navigation"));
            return new Column(List.of(navigation, viewport), attributes);
        }

        private void choose(String key) {
            setState(() -> current = key);
        }
    }
}
