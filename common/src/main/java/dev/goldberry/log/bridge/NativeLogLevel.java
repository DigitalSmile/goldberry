package dev.goldberry.log.bridge;

import org.slf4j.Logger;

/// The five levels a native library's message can arrive at, and how each one
/// reaches SLF4J.
///
/// Every logging library under Goldberry has its own ladder — GLib's
/// `GLogLevelFlags`, SDL's `SDL_LogPriority` — and none of them is SLF4J's. This
/// is the one rung they are all translated onto, so the mapping is decided once
/// per source and the routing is decided once here.
///
/// Each level checks and writes to the corresponding SLF4J level so that all
/// native sources share the same routing.
///
/// Read more:
/// [The platform's own libraries](https://goldberry.dev/docs/guide/logging.html#the-platforms-own-libraries).
public enum NativeLogLevel {

    /// Something the library could not do. GLib's `G_LOG_LEVEL_ERROR` and
    /// `_CRITICAL`, SDL's `SDL_LOG_PRIORITY_ERROR` and `_CRITICAL`.
    ERROR {
        @Override
        public boolean isEnabled(Logger logger) {
            return logger.isErrorEnabled();
        }

        @Override
        public void log(Logger logger, String message) {
            logger.error(message);
        }
    },

    /// Something the library did anyway and is unhappy about — the deprecation
    /// notices that are the common case.
    WARN {
        @Override
        public boolean isEnabled(Logger logger) {
            return logger.isWarnEnabled();
        }

        @Override
        public void log(Logger logger, String message) {
            logger.warn(message);
        }
    },

    /// An informational message about normal library operation.
    INFO {
        @Override
        public boolean isEnabled(Logger logger) {
            return logger.isInfoEnabled();
        }

        @Override
        public void log(Logger logger, String message) {
            logger.info(message);
        }
    },

    /// Diagnostic detail for investigating library behavior.
    DEBUG {
        @Override
        public boolean isEnabled(Logger logger) {
            return logger.isDebugEnabled();
        }

        @Override
        public void log(Logger logger, String message) {
            logger.debug(message);
        }
    },

    /// The most detailed diagnostics, including SDL trace and verbose messages
    /// and GLib debug messages.
    TRACE {
        @Override
        public boolean isEnabled(Logger logger) {
            return logger.isTraceEnabled();
        }

        @Override
        public void log(Logger logger, String message) {
            logger.trace(message);
        }
    };

    /// Whether `logger` would keep a message at this level.
    ///
    /// Asked **before** the message is read out of native memory, which is the
    /// only reason this is on the enum at all: a `debug` message from a library
    /// nobody is listening to should cost a level check and not a string copy
    /// across the FFM boundary.
    public abstract boolean isEnabled(Logger logger);

    /// Writes `message` to `logger` at this level.
    ///
    /// The message is the whole event — it carries no placeholders and is never
    /// formatted, because what arrives from C has already been formatted by the
    /// library that raised it. A `{}` in a native message is a literal brace.
    public abstract void log(Logger logger, String message);
}
