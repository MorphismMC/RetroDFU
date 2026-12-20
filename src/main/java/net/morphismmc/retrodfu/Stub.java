package net.morphismmc.retrodfu;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a public static compatibility implementation for a method on a newer API.
 * The patcher redirects matching direct calls to this stub. For instance calls the
 * first parameter is the receiver. Remaining parameters and the return type
 * must match the original erased signature exactly.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface Stub {
    /** Set for static calls, whose signature has no receiver. */
    Class<?> staticOwner() default void.class;

    /** Original method name, defaulting to the helper name. */
    String name() default "";

    /** Restrict matching to this binary caller class name. */
    String within() default "";
}
