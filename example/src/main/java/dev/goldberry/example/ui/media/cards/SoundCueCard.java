package dev.goldberry.example.ui.media.cards;

import org.jspecify.annotations.Nullable;

import dev.goldberry.audio.SoundEffect;
import dev.goldberry.audio.SoundEffects;
import dev.goldberry.example.ui.gallery.cards.ShowcaseCard;
import dev.goldberry.example.ui.media.MediaDocs;
import dev.goldberry.widget.BuildContext;
import dev.goldberry.widget.State;
import dev.goldberry.widget.Widget;
import dev.goldberry.widget.attr.Attributes;
import dev.goldberry.widgets.controls.button.Button;

/// Plays a short UI sound from the Audio screen.
///
/// Read more: [Audio and video](https://goldberry.dev/docs/components/media.html#the-module).
public record SoundCueCard() implements Widget.Stateful {

    @Override
    public State<?> createState() {
        return new CueState();
    }

    private static final class CueState extends State<SoundCueCard> {

        private static final SoundEffect CUE = cue();

        private @Nullable SoundEffects effects;

        @Override
        public Widget build(BuildContext context) {
            return new ShowcaseCard(
                            "audio-ui-sound",
                            "Short UI sounds",
                            "Play a short feedback cue with the core sound API. The cue can play while the audio player runs.",
                            MediaDocs.MODULE)
                    .of(new Button("Play cue", this::play).withAttributes(Attributes.NONE.id("audio-ui-sound-play")));
        }

        private void play() {
            if (effects == null) {
                effects = new SoundEffects();
            }
            effects.play(CUE);
        }

        @Override
        protected void dispose() {
            if (effects != null) {
                effects.close();
            }
            super.dispose();
        }

        private static SoundEffect cue() {
            var samples = new float[SoundEffect.SAMPLE_RATE / 10];
            for (int i = 0; i < samples.length; i++) {
                var envelope = Math.sin(Math.PI * i / (samples.length - 1));
                var phase = Math.TAU * 880 * i / SoundEffect.SAMPLE_RATE;
                samples[i] = (float) (0.18 * envelope * envelope * Math.sin(phase));
            }
            return SoundEffect.mono(samples);
        }
    }
}
