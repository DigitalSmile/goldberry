# Spelling integration

Spelling is shipped in `text-input`, `text-area` and `rich-input`. It is
opt-in, and applications supply a dictionary. The native Showcase embeds
the SCOWL English dictionary for the Forms screen. Setup and user-facing
behaviour are in the [forms guide](../book/src/components/forms.md#spell-checking).
The [spelling decision](../book/src/adr/0733-spelling-is-checked-by-lucenes-hunspell-in-a-module-of-its-own.md)
describes the provider boundary.

[Project verification](verification.md#native-spelling-checks)
