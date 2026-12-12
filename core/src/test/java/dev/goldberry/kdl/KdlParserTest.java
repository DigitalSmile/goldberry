package dev.goldberry.kdl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class KdlParserTest {

    private static KdlNode one(String markup) {
        var nodes = KdlParser.parse(markup);
        assertEquals(1, nodes.size(), () -> "expected one node, got " + nodes);
        return nodes.getFirst();
    }

    private static double number(KdlValue value) {
        return assertInstanceOf(KdlValue.Num.class, value).value();
    }

    @Nested
    @DisplayName("nodes")
    class Nodes {

        @Test
        @DisplayName("a bare node")
        void bareNode() {
            var node = one("separator");
            assertEquals("separator", node.name());
            assertTrue(node.arguments().isEmpty());
            assertTrue(node.children().isEmpty());
        }

        @Test
        @DisplayName("arguments, properties and children in one node")
        void everything() {
            var node = one("""
                    button id="apply" icon="check" "Apply" {
                      tooltip "Applies the change"
                    }
                    """);

            assertEquals("button", node.name());
            // String arguments are the primary content.
            assertEquals("Apply", node.argument().orElseThrow().asString());
            assertEquals("apply", node.stringProperty("id"));
            assertEquals("check", node.stringProperty("icon"));
            assertEquals(1, node.children().size());
            assertEquals("tooltip", node.children().getFirst().name());
        }

        @Test
        @DisplayName("a newline ends a node")
        void newlineEndsANode() {
            var nodes = KdlParser.parse("a\nb\nc");
            assertEquals(
                    List.of("a", "b", "c"), nodes.stream().map(KdlNode::name).toList());
        }

        @Test
        @DisplayName("a semicolon ends a node too")
        void semicolonEndsANode() {
            assertEquals(3, KdlParser.parse("a; b; c").size());
        }

        @Test
        @DisplayName("a child block still needs a separator before the next node")
        void separatorAfterChildren() {
            assertEquals(2, KdlParser.parse("a { b }; c").size());
            assertEquals(2, KdlParser.parse("a { b }\nc").size());
            assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("a { b } c"));
        }

        @Test
        @DisplayName("a backslash continues a node across a newline")
        void escline() {
            var node = one("""
                    button \\
                      id="apply" \\
                      "Apply"
                    """);
            assertEquals("apply", node.stringProperty("id"));
            assertEquals("Apply", node.argument().orElseThrow().asString());
        }

        @Test
        void continuationAllowsCommentsButRequiresANewline() {
            var node = one("x \\ // more\r\n a=\"text\" \\ /* nested /* ok */ comment */ \n b=2");
            assertEquals("text", node.stringProperty("a"));
            assertEquals(2, number(node.property("b").orElseThrow()));
            assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("x \\ a=1"));
            assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("x \\ // missing newline"));
        }

        @Test
        @DisplayName("children nest to depth")
        void nesting() {
            var root = one("""
                    window {
                      row {
                        column {
                          button "Deep"
                        }
                      }
                    }
                    """);
            var button =
                    root.children().getFirst().children().getFirst().children().getFirst();
            assertEquals("button", button.name());
            assertEquals("Deep", button.argument().orElseThrow().asString());
        }

        @Test
        @DisplayName("a repeated property keeps the last, as KDL specifies")
        void repeatedProperty() {
            assertEquals("second", one("a k=\"first\" k=\"second\"").stringProperty("k"));
        }

        @Test
        @DisplayName("nodes remember where they came from")
        void positions() {
            var nodes = KdlParser.parse("a\n\n  b");
            assertEquals(1, nodes.get(0).line());
            assertEquals(3, nodes.get(1).line());
            assertEquals(3, nodes.get(1).column());
        }
    }

    @Nested
    @DisplayName("values")
    class Values {

        @Test
        @DisplayName("quoted strings, with escapes")
        void strings() {
            assertEquals("a\nb", one("a x=\"a\\nb\"").stringProperty("x"));
            assertEquals("a\"b", one("a x=\"a\\\"b\"").stringProperty("x"));
            assertEquals("→", one("a x=\"\\u{2192}\"").stringProperty("x"));
        }

        @Test
        void escapesRequireScalarValues() {
            for (var hex : List.of("d800", "dfff", "110000", "broken")) {
                var error = assertThrows(KdlSyntaxException.class, () -> one("a\nb \"\\u{" + hex + "}\""));
                assertEquals(2, error.line());
                assertTrue(error.getMessage().contains("Unicode scalar value"));
            }
            assertEquals(
                    Character.toString(0x1D800),
                    one("a \"\\u{1d800}\"").argument().orElseThrow().asString());
        }

        @Test
        void quotedAndRawArgumentsRetainTheirValuesBesideStringKeys() {
            var node = one("a \"x\\ny\" ##\"\\n\"## \"key\"=\"value\"");
            assertEquals(List.of(new KdlValue.Str("x\ny"), new KdlValue.Str("\\n")), node.arguments());
            assertEquals("value", node.stringProperty("key"));
        }

        @Test
        @DisplayName("a raw string takes no escapes")
        void rawStrings() {
            // The point of a raw string: a Windows path or a regex without
            // doubling every backslash.
            assertEquals("C:\\Users\\n", one("a x=#\"C:\\Users\\n\"#").stringProperty("x"));
        }

        @Test
        @DisplayName("a raw string can fence around a quote")
        void rawStringFencing() {
            assertEquals("say \"#\" here", one("a x=##\"say \"#\" here\"##").stringProperty("x"));
        }

        @ParameterizedTest
        @CsvSource({
            "'a x=1', 1",
            "'a x=-2.5', -2.5",
            "'a x=1.5e3', 1500",
            "'a x=1_000', 1000",
            "'a x=0xff', 255",
            "'a x=0o17', 15",
            "'a x=0b1010', 10",
        })
        @DisplayName("numbers, in every radix KDL allows")
        void numbers(String markup, double expected) {
            assertEquals(expected, number(one(markup).property("x").orElseThrow()));
        }

        @Test
        @DisplayName("keywords are #-prefixed in KDL 2.0")
        void keywords() {
            // The change from 1.0 that a parser written from memory gets wrong:
            // bare `true` is not a boolean, it is not even a legal argument.
            assertEquals(new KdlValue.Bool(true), one("a x=#true").property("x").orElseThrow());
            assertEquals(
                    new KdlValue.Bool(false), one("a x=#false").property("x").orElseThrow());
            assertSame(KdlValue.Null.NULL, one("a x=#null").property("x").orElseThrow());
            assertTrue(Double.isInfinite(number(one("a x=#inf").property("x").orElseThrow())));
            assertTrue(Double.isNaN(number(one("a x=#nan").property("x").orElseThrow())));
        }

        @Test
        @DisplayName("a bare word is not a value")
        void bareWordsAreNotValues() {
            // KDL 2.0 removed bare-word arguments; `enabled true` is an error
            // rather than a string "true", which is what makes #true necessary.
            assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("a true"));
        }

        @Test
        @DisplayName("a quoted node name is allowed")
        void quotedIdentifiers() {
            assertEquals("has space", one("\"has space\" x=1").name());
        }

        @Test
        @DisplayName("a quoted or raw-string property name is allowed too")
        void quotedPropertyNames() {
            // Caught a property key that had to be a bare identifier: `"my key"=1`
            // is legal KDL 2.0 and the class doc promised quoted identifiers, but
            // only node names were given one -- a quoted key was read as an
            // argument and then refused at the "=".
            var node = one("""
                    a "my key"=1 #"raw key"#=2 plain=3
                    """);
            assertEquals(1, number(node.property("my key").orElseThrow()));
            assertEquals(2, number(node.property("raw key").orElseThrow()));
            assertEquals(3, number(node.property("plain").orElseThrow()));
            assertTrue(node.arguments().isEmpty());

            // A string key is not a licence for any value on the left: "1=2" is
            // still the error it was.
            var thrown = assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("a 1=2"));
            assertTrue(thrown.getMessage().contains("must be an identifier"));
        }

        @Test
        @DisplayName("asInt refuses a number that is not whole")
        void asInt() {
            var whole = (KdlValue.Num) one("a x=720").property("x").orElseThrow();
            assertEquals(720, whole.asInt());

            var fractional = (KdlValue.Num) one("a x=7.5").property("x").orElseThrow();
            // Truncating silently is how a window ends up a pixel narrow with no
            // explanation.
            assertThrows(KdlSyntaxException.class, fractional::asInt);
        }
    }

    @Nested
    @DisplayName("comments")
    class Comments {

        @Test
        @DisplayName("line and block comments")
        void basic() {
            assertEquals(1, KdlParser.parse("// gone\na\n/* also gone */").size());
        }

        @Test
        @DisplayName("block comments nest")
        void nestingBlockComments() {
            // The one place KDL differs from C, and where a naive scanner ends
            // the comment at the first "*/" and then chokes on the rest.
            assertEquals(
                    1,
                    KdlParser.parse("/* outer /* inner */ still comment */ a").size());
        }

        @Test
        @DisplayName("/- comments out a whole node, children and all")
        void slashdashNode() {
            var nodes = KdlParser.parse("""
                    a
                    /-b {
                      child "kept out too"
                    }
                    c
                    """);
            assertEquals(List.of("a", "c"), nodes.stream().map(KdlNode::name).toList());
        }

        @Test
        @DisplayName("/- comments out a single argument or property")
        void slashdashEntry() {
            var node = one("a /-\"skipped\" \"kept\" /-x=1 y=2");

            assertEquals(1, node.arguments().size());
            assertEquals("kept", node.argument().orElseThrow().asString());
            assertTrue(node.property("x").isEmpty());
            assertEquals(2, number(node.property("y").orElseThrow()));
        }

        @Test
        @DisplayName("/- comments out a child block")
        void slashdashChildren() {
            var node = one("a /-{ b; c }");
            assertTrue(node.children().isEmpty());
        }

        @Test
        @DisplayName("an unterminated block comment is refused")
        void unterminated() {
            assertThrows(KdlSyntaxException.class, () -> KdlParser.parse("a /* oops"));
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "node /-", // nothing at all after it
                    "node /-   ", // only whitespace
                    "node /- // and a comment\n", // trivia that runs to the end
                    "/-", // not even a node
                })
        @DisplayName("a /- with nothing left to comment out is refused, not read past the end")
        void danglingSlashdash(String markup) {
            // Caught a missing atEnd() guard: the trivia after "/-" ran to the end
            // of the input and the next peek() threw StringIndexOutOfBoundsException
            // -- an unchecked leak from a parser that promises KdlSyntaxException.
            var thrown = assertThrows(KdlSyntaxException.class, () -> KdlParser.parse(markup));
            assertTrue(thrown.line() >= 1, () -> "no position on: " + thrown.getMessage());
        }
    }

    @Nested
    @DisplayName("what this subset refuses")
    class Refused {

        /// Every input the subset refuses, and — for the two features KDL 2.0 has
        /// and this does not — the word the refusal must carry, so a reader is
        /// told "not supported here" rather than "unexpected token". Everything
        /// refused carries a **position**, which is what makes a refusal usable
        /// at all; the sentence around it is free to change.
        static Stream<Arguments> refusals() {
            return Stream.of(
                    arguments("a type annotation is named rather than dropped", "(u8)a x=1", "type annotation"),
                    arguments(
                            "a multi-line string is named rather than mis-reported",
                            "a x=\"\"\"\nhello\n\"\"\"",
                            "multi-line"),
                    arguments("an unclosed child block", "a {", null),
                    arguments("a stray close", "}", null),
                    arguments("a property with no value", "a x=", null),
                    arguments("an unterminated string", "a \"unterminated", null),
                    arguments("an identifier that looks like a number", "1abc", null));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("refusals")
        @DisplayName("malformed markup is refused with a position, and a missing feature is refused by name")
        void refused(String what, String markup, String named) {
            var thrown = assertThrows(KdlSyntaxException.class, () -> KdlParser.parse(markup), what);

            assertTrue(thrown.line() >= 1, () -> "no position on: " + thrown.getMessage());
            if (named != null) {
                assertTrue(thrown.getMessage().contains(named), thrown.getMessage());
            }
        }
    }

    @Nested
    @DisplayName("the settings window from the architecture document")
    class ArchitectureExample {

        @Test
        @DisplayName("parses whole, with the structure the document describes")
        void settingsWindow() {
            // Lifted from the architecture document, which makes this the test
            // that the documented example is actually valid markup.
            var nodes = KdlParser.parse("""
                    window title="Settings" width=720 height=480 {
                      menubar {
                        menu "File" {
                          item "Save" icon="save" accel="Ctrl+S" action="save"
                          separator
                          item "Quit" accel="Ctrl+Q" action="quit"
                        }
                      }
                      row class="root" {
                        column class="sidebar" {
                          button id="apply" icon="check" "Apply"
                          checkbox id="frost" bind="prefs.frost" "Enable frost"
                          progress id="scan" max=100
                        }
                        scroll {
                          form {
                            field label="Name"  { text-input id="name" placeholder="…" }
                            field label="Theme" { select id="theme" options="light;dark;system" }
                          }
                        }
                      }
                    }
                    """);

            assertEquals(1, nodes.size());
            var window = nodes.getFirst();
            assertEquals("window", window.name());
            assertEquals("Settings", window.stringProperty("title"));
            assertEquals(720, ((KdlValue.Num) window.property("width").orElseThrow()).asInt());

            var menu = window.childrenNamed("menubar")
                    .getFirst()
                    .childrenNamed("menu")
                    .getFirst();
            assertEquals("File", menu.argument().orElseThrow().asString());
            assertEquals(3, menu.children().size());
            assertEquals("separator", menu.children().get(1).name());

            var sidebar = window.childrenNamed("row")
                    .getFirst()
                    .childrenNamed("column")
                    .getFirst();
            assertEquals("sidebar", sidebar.stringProperty("class"));
            var button = sidebar.childrenNamed("button").getFirst();
            assertEquals("Apply", button.argument().orElseThrow().asString());
            assertEquals("apply", button.stringProperty("id"));

            // A hyphenated node name has to survive the bare-identifier rules.
            var input = window.childrenNamed("row")
                    .getFirst()
                    .childrenNamed("scroll")
                    .getFirst()
                    .childrenNamed("form")
                    .getFirst()
                    .childrenNamed("field")
                    .getFirst()
                    .childrenNamed("text-input")
                    .getFirst();
            assertEquals("name", input.stringProperty("id"));
        }
    }
}
