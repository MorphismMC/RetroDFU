package net.morphismmc.retrodfu;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

// Log4j 2.0-beta9 only provides varargs for these fixed-arity calls.
@Adapter(from = "org.slf4j.Logger", to = Logger.class)
@Adapter(from = "org.slf4j.LoggerFactory", to = LogManager.class)
public final class Log4jCompat {
    private Log4jCompat() {}

    @Stub
    public static void info(Logger logger, String format, @Nullable Object first, @Nullable Object second) {
        logger.info(format, first, second);
    }

    @Stub
    public static void warn(Logger logger, String format, @Nullable Object first, @Nullable Object second) {
        logger.warn(format, first, second);
    }
}
