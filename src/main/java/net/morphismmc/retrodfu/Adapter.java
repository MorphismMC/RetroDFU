package net.morphismmc.retrodfu;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Maps an exact type reference to its compatibility type before matching {@link Stub} calls.
 * Mappings apply once across the patched classes, independently of the declaring class.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
@Repeatable(Adapter.List.class)
public @interface Adapter {
    /** Source binary name, using dots for packages and {@code $} for nested classes. */
    String from();

    /** Replacement class or interface available on the game classpath. */
    Class<?> to();

    /** Stores multiple type mappings on one compatibility class. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.TYPE)
    @interface List {
        Adapter[] value();
    }
}
