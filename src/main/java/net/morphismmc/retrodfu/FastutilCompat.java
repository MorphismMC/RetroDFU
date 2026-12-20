/*
 * Portions of this file derive from fastutil (https://github.com/vigna/fastutil),
 * copyright Sebastiano Vigna, licensed under the Apache License, Version 2.0
 * (see META-INF/licenses/LICENSE-fastutil.txt).
 */

package net.morphismmc.retrodfu;

import it.unimi.dsi.fastutil.ints.*;
import it.unimi.dsi.fastutil.longs.*;
import it.unimi.dsi.fastutil.objects.*;
import java.util.Objects;
import java.util.PrimitiveIterator;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;

public final class FastutilCompat {

    private FastutilCompat() {}

    @Stub(staticOwner = IntArrayList.class)
    public static IntArrayList toList(IntStream stream) {
        return IntArrayList.wrap(stream.toArray());
    }

    @Stub(staticOwner = LongArrayList.class)
    public static LongArrayList toList(LongStream stream) {
        return LongArrayList.wrap(stream.toArray());
    }

    @Stub
    public static IntStream intStream(IntList list) {
        IntIterator iterator = list.iterator();
        PrimitiveIterator.OfInt adapter = new PrimitiveIterator.OfInt() {
            @Override
            public boolean hasNext() {
                return iterator.hasNext();
            }

            @Override
            public int nextInt() {
                return iterator.nextInt();
            }
        };
        return StreamSupport.intStream(
                Spliterators.spliterator(adapter, list.size(), Spliterator.ORDERED | Spliterator.NONNULL), false);
    }

    @Stub
    public static LongStream longStream(LongList list) {
        LongIterator iterator = list.iterator();
        PrimitiveIterator.OfLong adapter = new PrimitiveIterator.OfLong() {
            @Override
            public boolean hasNext() {
                return iterator.hasNext();
            }

            @Override
            public long nextLong() {
                return iterator.nextLong();
            }
        };
        return StreamSupport.longStream(
                Spliterators.spliterator(adapter, list.size(), Spliterator.ORDERED | Spliterator.NONNULL), false);
    }

    @Stub(name = "computeIfAbsent", within = "com.mojang.datafixers.types.families.RecursiveTypeFamily")
    @SuppressWarnings({"UnusedReturnValue", "SynchronizationOnLocalVariableOrMethodParameter"})
    public static <V extends @Nullable Object> @Nullable V synchronizedComputeIfAbsent(
            Int2ObjectMap<V> map, int key, Int2ObjectFunction<? extends V> mappingFunction) {
        synchronized (map) {
            return computeIfAbsent(map, key, mappingFunction);
        }
    }

    @Stub(name = "computeIfAbsent", within = "com.mojang.datafixers.DataFixerUpper")
    @SuppressWarnings({"UnusedReturnValue", "SynchronizationOnLocalVariableOrMethodParameter"})
    public static <V extends @Nullable Object> @Nullable V synchronizedComputeIfAbsent(
            Long2ObjectMap<V> map, long key, Long2ObjectFunction<? extends V> mappingFunction) {
        synchronized (map) {
            return computeIfAbsent(map, key, mappingFunction);
        }
    }

    @SuppressWarnings("ReferenceEquality") // fastutil compares the default sentinel by identity.
    static <V extends @Nullable Object> @Nullable V computeIfAbsent(
            Int2ObjectMap<V> map, int key, Int2ObjectFunction<? extends V> mappingFunction) {
        Objects.requireNonNull(mappingFunction);
        V value = map.get(key);
        if (value != map.defaultReturnValue() || map.containsKey(key)) {
            return value;
        }
        // RecursiveTypeFamily's lambda relies on fastutil 8.5's containsKey default of true.
        // Calling mappingFunction.containsKey(key) on 7.1.0 would throw AbstractMethodError.
        value = mappingFunction.get(key);
        map.put(key, value);
        return value;
    }

    @SuppressWarnings("ReferenceEquality")
    static <V extends @Nullable Object> @Nullable V computeIfAbsent(
            Long2ObjectMap<V> map, long key, Long2ObjectFunction<? extends V> mappingFunction) {
        Objects.requireNonNull(mappingFunction);
        V value = map.get(key);
        if (value != map.defaultReturnValue() || map.containsKey(key)) {
            return value;
        }
        // DataFixerUpper's lambda relies on fastutil 8.5's containsKey default of true.
        // Calling mappingFunction.containsKey(key) on 7.1.0 would throw AbstractMethodError.
        value = mappingFunction.get(key);
        map.put(key, value);
        return value;
    }

    @Stub
    public static <K> int getOrDefault(Object2IntMap<K> map, @Nullable Object key, int defaultValue) {
        int value = map.getInt(key);
        // A stored value equal to the map's default still counts as present.
        return value != map.defaultReturnValue() || map.containsKey(key) ? value : defaultValue;
    }

    @Stub(staticOwner = Object2ObjectMaps.class)
    public static <K, V> ObjectIterable<Object2ObjectMap.Entry<K, V>> fastIterable(Object2ObjectMap<K, V> map) {
        ObjectSet<Object2ObjectMap.Entry<K, V>> entries = map.object2ObjectEntrySet();
        if (entries instanceof Object2ObjectMap.FastEntrySet) {
            Object2ObjectMap.FastEntrySet<K, V> fast = (Object2ObjectMap.FastEntrySet<K, V>) entries;
            return fast::fastIterator;
        }
        return entries;
    }
}
