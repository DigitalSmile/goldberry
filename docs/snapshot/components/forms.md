# Fields and forms

## `text-input`

The menu checks each command again when you choose it. If the model makes
the field read-only while the menu is open, Cut and Paste leave both the
field and the clipboard unchanged.

Pasting into a single line turns tabs into spaces. A run of spaces and
tabs containing a line break becomes one space. Other runs retain their
length. The field applies its length limit after this conversion.

## `text-area`

Scroll with the wheel or drag the scrollbar to read another part of a
focused text area. The view stays there even if the caret is off screen.
Moving the caret, typing or undoing an edit brings it back into view.

## Spell checking

### The menu

A suggestion applies only if the same whole word still occupies its original
range. Edits elsewhere can leave the suggestion usable. If a dictionary
fails, the warning names the operation, language and exception class. It
omits the word and the exception message.

`PersonalDictionary.addAll` checks every word before adding any. If a
word is invalid, the dictionary stays unchanged. A successful import
notifies listeners once if it added at least one new word.

The personal dictionary lives in memory. To keep words between runs,
load the saved list before listening for changes. Pass a handler that
tells the user when a save fails. The listener runs on the thread that
changed the dictionary. Close the subscription when saving should stop.

```java
public static Subscription saveWords(Path saved, Consumer<IOException> reportFailure) throws IOException {
    var personal = SpellCheckers.personal(Locale.US);
    if (Files.exists(saved)) {
        personal.addAll(Files.readAllLines(saved));
    }
    return personal.onChange(() -> {
        try {
            Files.write(saved, personal.words());
        } catch (IOException failure) {
            reportFailure.accept(failure);
        }
    });
}
```

`personal.contains(word)` checks the exact spelling and the lowercase
form for the dictionary's language. Adding `goldberry` accepts `Goldberry`
and `GOLDBERRY`. Adding only `Goldberry` accepts just `Goldberry`.

## `field`

### The validation model

For a `text-input` with `suggestions=` or a `select` with `options=`, the
field validates the text or selection named by `bind=`. Changing the list
of matches leaves the entered value alone. Without a value binding the
field only provides layout. A stable `id` lets either control keep its
editing state when the parent reorders its children.

An empty date selection or collection reaches validators as an empty
string. A required date picker or multiple-choice select therefore needs
at least one selection before the application rule runs.

Return `Validator.Result.VALID` for success. A failure needs a nonblank
message. Both `Validator.Result.invalid(message)` and the public constructor
reject empty or whitespace-only messages.

## `form`

Start with an empty name, such as `var name = Property.of("");`. The Name
field validates this value, and each edit updates it. The placeholder
does not count as a name.

<div class="gb-tabs">

```kdl
form controller="signup.form" submit="signup.enlist" {
  field label="Name" required=#true {
    text-input bind="signup.full-name" change="signup.set-full-name" placeholder="Peregrin Took"
  }
  field label="Port" { text-input placeholder="8080" filter="digits" }
}
```

```java
public static Form signup(FormController controller, Property<String> name, Runnable enlist) {
    return new Form(
            new Field("Name", TextInput.of(name, name::set).placeholder("Peregrin Took")).required(true),
            new Field("Port", new TextInput().placeholder("8080").filter(TextFilter.DIGITS)))
        .controller(controller)
        .onSubmit(enlist);
}
```

</div>

Mount the form before calling `controller.submit()`. With an empty name,
it returns `false` and `controller.errors()` lists the required field's
message. Once the name is valid, submitting runs `enlist`. You can check
validity with `controller.isValid()` and clear messages with `controller.reset()`.

## `code-input`

Changing `type` or `length` keeps the accepted characters that fit. For
example, switching from six alphanumeric boxes to three digit boxes turns
`A1B23` into `123`. The rebuild sends no events. If you add boxes, filling
the last one again sends `change` followed by `complete`.

## `date-picker`

The field uses the locale's short date order and separators with a full
year. In the US, January 1, 1999 appears as `1/1/1999`. An incomplete date,
an impossible date such as `2/31/2026`, or a day excluded by `min`, `max` or
`disabledDates` stays in the field while you edit. It leaves the model
unchanged. Opening the calendar with that text starts with no selection.
For a range, both endpoints must be allowed when you choose the second day.

Markup sends the formatted text to `change`. To read a single date, handle
blank text as a cleared field and parse the rest with
`DateFormat.of(Locale.getDefault(Locale.Category.FORMAT)).formatter()`.
In Java, a formatter supplied through `DateFormat.of(formatter)` keeps its
own parsing rules.

For a range, `new DateFormat(DateTimeFormatter.ISO_LOCAL_DATE, " / ")`
writes and reads `2026-09-08 / 2026-09-21`. The separator must be nonempty.
The field also accepts the usual en dash, spaced hyphen and ` to ` spellings.

## `time-picker`

The built-in formats reject invalid times. For example, with seconds shown,
type `00:00:00` for midnight. Enter and Space accept the time shown on the
wheels only if it satisfies `min`, `max` and `disabledTimes`. This also applies
to the fallback shown when the field is empty. A formatter supplied through
`TimeFormat.of(formatter)` keeps its own parsing rules.

If a change in precision removes the wheel you were using, the arrow keys
move to the last visible wheel. For example, switching from seconds to
minutes while editing seconds makes Up and Down adjust minutes.
