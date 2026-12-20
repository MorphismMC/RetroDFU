/*
 * Portions of this file derive from Guava (https://github.com/google/guava),
 * copyright The Guava Authors, licensed under the Apache License, Version 2.0
 * (see META-INF/licenses/LICENSE-guava.txt).
 */

package net.morphismmc.retrodfu;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.reflect.TypeToken;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collector;
import org.jspecify.annotations.Nullable;

public final class GuavaCompat {

    private GuavaCompat() {}

    @Stub(staticOwner = ImmutableList.class, name = "builderWithExpectedSize")
    public static <E> ImmutableList.Builder<E> listBuilderWithExpectedSize(int expectedSize) {
        checkExpectedSize(expectedSize);
        return ImmutableList.builder();
    }

    @Stub(staticOwner = ImmutableMap.class, name = "builderWithExpectedSize")
    public static <K, V> ImmutableMap.Builder<K, V> mapBuilderWithExpectedSize(int expectedSize) {
        checkExpectedSize(expectedSize);
        return ImmutableMap.builder();
    }

    private static void checkExpectedSize(int expectedSize) {
        if (expectedSize < 0) {
            throw new IllegalArgumentException("expectedSize cannot be negative but was: " + expectedSize);
        }
    }

    @Stub
    public static <K, V> ImmutableMap<K, V> buildKeepingLast(ImmutableMap.Builder<K, V> builder) {
        try {
            return builder.build();
        } catch (IllegalArgumentException duplicates) {
            // Replacing a value in LinkedHashMap preserves the key's first insertion position.
            Map<K, V> lastWins = new LinkedHashMap<>();
            for (Map.Entry<K, V> entry : entriesOf(builder)) {
                lastWins.put(entry.getKey(), entry.getValue());
            }
            return ImmutableMap.copyOf(lastWins);
        }
    }

    // Guava 17 and 21 expose no public way to recover entries after a duplicate-key failure.
    private static final class BuilderAccess {
        private static final Field ENTRIES = lookup("entries");
        private static final Field SIZE = lookup("size");

        private static Field lookup(String name) {
            try {
                Field field = ImmutableMap.Builder.class.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new LinkageError("Cannot access ImmutableMap.Builder." + name, e);
            }
        }
    }

    private static <K, V> List<Map.Entry<K, V>> entriesOf(ImmutableMap.Builder<K, V> builder) {
        try {
            @SuppressWarnings("unchecked")
            Map.Entry<K, V>[] elements = (Map.Entry<K, V>[]) BuilderAccess.ENTRIES.get(builder);
            return Arrays.asList(elements).subList(0, BuilderAccess.SIZE.getInt(builder));
        } catch (IllegalAccessException | ClassCastException | LinkageError e) {
            throw new UnsupportedOperationException(
                    "Cannot read ImmutableMap.Builder entries on this Guava version", e);
        }
    }

    @Stub(staticOwner = ImmutableMap.class)
    public static <T extends @Nullable Object, K, V> Collector<T, ?, ImmutableMap<K, V>> toImmutableMap(
            Function<? super T, ? extends K> keyFunction, Function<? super T, ? extends V> valueFunction) {
        return Collector.of(
                ImmutableMap::<K, V>builder,
                (builder, element) -> builder.put(keyFunction.apply(element), valueFunction.apply(element)),
                (left, right) -> left.putAll(right.build()),
                ImmutableMap.Builder::build);
    }

    @Stub(staticOwner = Suppliers.class)
    public static <T extends @Nullable Object> Supplier<T> memoize(Supplier<T> delegate) {
        if (delegate instanceof MemoizingSupplier) {
            return delegate;
        }
        return new MemoizingSupplier<>(delegate);
    }

    @Stub
    @SuppressWarnings("UnstableApiUsage")
    public static boolean isSupertypeOf(TypeToken<?> type, TypeToken<?> other) {
        try {
            return (boolean) TypeTokenAccess.IS_SUPERTYPE_OF.invokeExact(type, other);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new UnsupportedOperationException("TypeToken subtype check failed", t);
        }
    }

    @SuppressWarnings("UnstableApiUsage")
    private static final class TypeTokenAccess {
        private static final MethodHandle IS_SUPERTYPE_OF = lookup();

        private static MethodHandle lookup() {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodType signature = MethodType.methodType(boolean.class, TypeToken.class);
            try {
                try {
                    return lookup.findVirtual(TypeToken.class, "isSupertypeOf", signature);
                } catch (NoSuchMethodException ignored) {
                    // Guava 17 uses the original name.
                    return lookup.findVirtual(TypeToken.class, "isAssignableFrom", signature);
                }
            } catch (ReflectiveOperationException e) {
                throw new LinkageError("Cannot resolve the Guava TypeToken subtype check", e);
            }
        }
    }

    // DFU expects a JDK Supplier, but Guava 17's Supplier predates that interface.
    private static final class MemoizingSupplier<T extends @Nullable Object>
            implements Supplier<T>, java.util.function.Supplier<T> {

        private final Supplier<T> memoized;
        private volatile @Nullable Supplier<T> delegate;

        MemoizingSupplier(Supplier<T> delegate) {
            this.delegate = Objects.requireNonNull(delegate);
            // Older Guava retains its input supplier, so capture only the bridge.
            this.memoized = Suppliers.memoize(this::compute);
        }

        private T compute() {
            T result = Objects.requireNonNull(delegate).get();
            delegate = null;
            return result;
        }

        @Override
        public T get() {
            return memoized.get();
        }

        @Override
        public String toString() {
            Supplier<T> pending = delegate;
            return "Suppliers.memoize(" + (pending == null ? "<supplier that returned " + get() + ">" : pending) + ")";
        }
    }
}
