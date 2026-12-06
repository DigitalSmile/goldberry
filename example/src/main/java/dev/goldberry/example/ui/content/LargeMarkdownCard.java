package dev.goldberry.example.ui.content;

import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.markdown.Markdown;
import dev.goldberry.markdown.model.Document;
import dev.goldberry.markdown.view.MarkdownView;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;
import dev.goldberry.widgets.core.Column;
import dev.goldberry.widgets.core.Row;
import dev.goldberry.widgets.overlay.dialog.Dialog;
import dev.goldberry.widgets.overlay.dialog.DialogAction;
import dev.goldberry.widgets.overlay.dialog.Dialogs;

final class LargeMarkdownCard implements Widget.Stateless {

    static final String CARD_ID = "large-markdown-preview";
    static final String OPEN_ID = "large-markdown-open";
    static final String SECTIONS_ID = "large-markdown-sections";
    static final String DIALOG_ID = "large-markdown-dialog";
    static final String DOCUMENT_ID = "large-markdown-document";

    private static final ShowcaseCard CARD = new ShowcaseCard(
            CARD_ID,
            "Large Markdown preview",
            "Scroll through a 240-section maintenance log and copy text across sections.",
            MarkdownChapter.CHAPTER);

    @Override
    public Widget build(BuildContext context) {
        var host = context.host();
        return CARD.of(new Row(
                        new Button(
                                        "Open scrolling preview",
                                        () -> host.ifPresent(window -> Dialogs.show(window, dialog(true))))
                                .id(OPEN_ID),
                        new Button(
                                        "Browse by section",
                                        () -> host.ifPresent(window -> Dialogs.show(window, dialog(false))))
                                .id(SECTIONS_ID))
                .styled("large-markdown-actions"));
    }

    private static Dialog dialog(boolean continuous) {
        var view = MarkdownView.of(Sample.DOCUMENT).id(DOCUMENT_ID);
        var preview = continuous ? new Column(view.virtualized()).id("large-markdown-scroll-pane") : view.sectioned();
        return new Dialog("Maintenance log", preview, new DialogAction("Close", DialogAction.Role.DISMISSIVE, () -> {}))
                .withAttributes(Attributes.NONE.id(DIALOG_ID));
    }

    private static final class Sample {
        private static final Document DOCUMENT = Markdown.parse(maintenanceLog());

        private static String maintenanceLog() {
            var source = new StringBuilder();
            for (var window = 1; window <= 240; window++) {
                source.append("## Maintenance window ").append(window).append("\n\n");
                source.append("""
                        The release group documented this window so the next team can repeat the checks. The notes
                        record the starting conditions and the observations that affected the handover.

                        **Before the change.** Save the current configuration and record the versions installed on
                        the primary and standby systems. Confirm both can serve the smoke test independently.

                        **During the window.** Apply the change to the standby system first. Compare its start-up
                        log against the previous window and try a real request before moving traffic.

                        **Handover.** Record the health-check results, the roll-back point, and the next person on
                        call. Leave the service dashboard open until the scheduled check is finished.

                        """);
            }
            return source.toString();
        }
    }
}
