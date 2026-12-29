package dev.goldberry.example.ui.journey;

import org.jspecify.annotations.Nullable;

import dev.goldberry.Overlay;
import dev.goldberry.bind.Property;
import dev.goldberry.example.docs.DocLink;
import dev.goldberry.example.ui.collections.CompanyCard;
import dev.goldberry.example.ui.gallery.GalleryContext;
import dev.goldberry.example.ui.gallery.cards.ScreenHeader;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.form.field.Field;
import dev.goldberry.widgets.form.form.Form;
import dev.goldberry.widgets.form.form.FormController;
import dev.goldberry.widgets.form.textarea.TextArea;
import dev.goldberry.widgets.form.textinput.TextInput;
import dev.goldberry.widgets.overlay.dialog.Dialog;
import dev.goldberry.widgets.overlay.dialog.DialogAction;
import dev.goldberry.widgets.overlay.dialog.DialogAction.Role;
import dev.goldberry.widgets.overlay.dialog.Dialogs;
import dev.goldberry.widgets.panel.tabs.Tab;
import dev.goldberry.widgets.panel.tabs.Tabs;
import dev.goldberry.widgets.text.Text;

/// A small workspace. Edits last for this visit, including switches between tabs.
/// [Views](https://goldberry.dev/docs/applications.html#views)
public record JourneyChapter(GalleryContext context) implements Widget.Stateful {

    @Override
    public State<?> createState() {
        return new JourneyState();
    }

    private static final class JourneyState extends State<JourneyChapter> {
        private final FormController form = new FormController();
        private final Property<String> name = Property.of("");
        private String author = "Bilbo";
        private String page = "company";
        private String entry = "We reached Rivendell at dusk. Tomorrow we cross the pass.";
        private String draft = entry;
        private @Nullable Overlay review;

        @Override
        public Widget build(BuildContext context) {
            var tabs = new Tabs(
                            page,
                            new Tab("company", "Company", new CompanyCard(true)).id("journey-company"),
                            new Tab("journal", "Journal", journal(context)).id("journey-journal"),
                            new Tab("settings", "Settings", settings()).id("journey-settings"))
                    .onChange(next -> setState(() -> page = next))
                    .keepAlive(true);
            return new Column(
                            new ScreenHeader(
                                    "Journey planner",
                                    "Find travellers, write a journal entry and choose a byline. Changes last until you leave this screen.",
                                    DocLink.page("applications")),
                            tabs)
                    .id("screen-journey")
                    .styled("screen");
        }

        private Widget settings() {
            return new Column(
                            new Text("Journal settings").styled("card-title"),
                            new Form(new Field(
                                                    "Byline",
                                                    TextInput.of(name, name::set)
                                                            .placeholder("Your name")
                                                            .id("journey-name"),
                                                    new Text("This name appears above your journal entry.")
                                                            .styled("caption"))
                                            .required(true)
                                            .id("journey-author-field"))
                                    .styled("horizontal")
                                    .controller(form)
                                    .onSubmit(() ->
                                            setState(() -> author = name.get().strip())),
                            widget().context().documents().document("journey-access.kdl"),
                            new Row(
                                            new Button("Save settings", form::submit)
                                                    .styled("primary")
                                                    .id("journey-save"),
                                            new Text("Current byline · " + author)
                                                    .styled("caption")
                                                    .id("journey-byline"))
                                    .styled("journey-actions"))
                    .styled("journey-section");
        }

        private Widget journal(BuildContext context) {
            var dirty = !entry.equals(draft);
            return new Column(
                            new Text("The road east").styled("card-title"),
                            new Text("Rivendell · by " + author)
                                    .styled("caption")
                                    .id("journal-author"),
                            new TextArea(draft, next -> setState(() -> draft = next))
                                    .rows(8)
                                    .withAttributes(
                                            Attributes.NONE.id("journal-entry").name("Journal entry")),
                            new Row(
                                            new Button("Review changes", () -> review(context))
                                                    .styled("primary")
                                                    .disabled(!dirty)
                                                    .id("journal-review"),
                                            new Text(dirty ? "Unsaved changes" : "Saved")
                                                    .styled("caption")
                                                    .id("journal-status"))
                                    .styled("journey-actions"))
                    .styled("journey-section");
        }

        private void review(BuildContext context) {
            review = Dialogs.show(
                    context.host().orElseThrow(),
                    new Dialog(
                            "Save journal entry?",
                            new Text("Discarding restores the last saved text."),
                            new DialogAction("Cancel", Role.DISMISSIVE, this::closeReview).id("journal-cancel"),
                            new DialogAction("Discard", Role.DESTRUCTIVE, () -> {
                                        closeReview();
                                        setState(() -> draft = entry);
                                    })
                                    .id("journal-discard"),
                            new DialogAction("Save", Role.AFFIRMATIVE, () -> {
                                        closeReview();
                                        setState(() -> entry = draft);
                                    })
                                    .id("journal-save")));
        }

        private void closeReview() {
            if (review != null) {
                review.remove();
                review = null;
            }
        }

        @Override
        protected void dispose() {
            closeReview();
        }
    }
}
