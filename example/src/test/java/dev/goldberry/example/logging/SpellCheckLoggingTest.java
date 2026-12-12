package dev.goldberry.example.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import dev.goldberry.text.spell.SpellCheck;
import dev.goldberry.text.spell.SpellChecker;
import dev.goldberry.text.spell.SpellCheckers;

class SpellCheckLoggingTest {

    @Test
    void warningsOmitFieldTextEvenWhenTheCheckerRepeatsIt() {
        var checker = new SpellChecker() {
            @Override
            public Locale locale() {
                return Locale.US;
            }

            @Override
            public boolean isCorrect(String word) {
                throw new IllegalStateException(word);
            }

            @Override
            public List<String> suggest(String word, int limit) {
                throw new IllegalStateException(word);
            }
        };
        var word = "confidential";
        var personal = SpellCheckers.personal(checker.locale());
        var logger = (Logger) LoggerFactory.getLogger(SpellCheck.class);
        var previous = logger.getLevel();
        var warnings = new ListAppender<ILoggingEvent>();
        warnings.start();
        logger.setLevel(Level.WARN);
        logger.addAppender(warnings);
        try (var check = new SpellCheck(checker, personal, SpellCheck.Threads.IMMEDIATE)) {
            assertTrue(check.misspellings(word).isEmpty());
            var answers = new ArrayList<List<String>>();
            check.suggest(word, 5, answers::add);
            assertEquals(List.of(List.of()), answers);
        } finally {
            logger.detachAppender(warnings);
            logger.setLevel(previous);
            warnings.stop();
        }

        assertEquals(2, warnings.list.size());
        assertTrue(warnings.list.getFirst().getFormattedMessage().contains("check"));
        assertTrue(warnings.list.getLast().getFormattedMessage().contains("suggest"));
        for (var warning : warnings.list) {
            var message = warning.getFormattedMessage();
            assertEquals(Level.WARN, warning.getLevel());
            assertTrue(message.contains("en_US"));
            assertTrue(message.contains(IllegalStateException.class.getName()));
            assertFalse(message.contains(word));
            assertNull(warning.getThrowableProxy());
        }
    }
}
