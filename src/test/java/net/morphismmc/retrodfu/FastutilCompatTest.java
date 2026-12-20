package net.morphismmc.retrodfu;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectFunction;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterable;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

public class FastutilCompatTest {

    @Test
    public void intStreamRoundTripPreservesSizeAndOrder() {
        int[] values = {4, 2, 7};
        IntArrayList list = FastutilCompat.toList(IntStream.of(values));
        assertArrayEquals(values, list.toIntArray());
        IntStream stream = FastutilCompat.intStream(list);
        assertEquals(values.length, stream.spliterator().getExactSizeIfKnown());
        assertArrayEquals(values, FastutilCompat.intStream(list).toArray());
    }

    @Test
    public void longStreamRoundTripPreservesSizeAndOrder() {
        long[] values = {4, 2, Long.MAX_VALUE};
        LongArrayList list = FastutilCompat.toList(LongStream.of(values));
        assertArrayEquals(values, list.toLongArray());
        LongStream stream = FastutilCompat.longStream(list);
        assertEquals(values.length, stream.spliterator().getExactSizeIfKnown());
        assertArrayEquals(values, FastutilCompat.longStream(list).toArray());
    }

    @Test
    public void typeCacheComputesOnceUnderTheWrapperMonitor() {
        Int2ObjectMap<String> types = Int2ObjectMaps.synchronize(new Int2ObjectOpenHashMap<>());
        types.defaultReturnValue("missing");
        IntMapping function = new IntMapping() {
            @Override
            public @Nullable String get(int key) {
                assertTrue(Thread.holdsLock(types));
                return super.get(key);
            }
        };
        assertEquals("k1", FastutilCompat.synchronizedComputeIfAbsent(types, 1, function));
        assertEquals("k1", types.get(1));
        assertEquals("k1", FastutilCompat.synchronizedComputeIfAbsent(types, 1, function));
        assertEquals(1, function.calls);
    }

    @Test
    public void ruleCacheComputesOnceUnderTheWrapperMonitor() {
        Long2ObjectMap<String> rules = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
        LongMapping function = new LongMapping() {
            @Override
            public String get(long key) {
                assertTrue(Thread.holdsLock(rules));
                return super.get(key);
            }
        };
        assertEquals("v2", FastutilCompat.synchronizedComputeIfAbsent(rules, 2L, function));
        assertEquals("v2", rules.get(2L));
        assertEquals("v2", FastutilCompat.synchronizedComputeIfAbsent(rules, 2L, function));
        assertEquals(1, function.calls);
    }

    @Test
    public void computeIfAbsentCachesNull() {
        Int2ObjectMap<String> map = new Int2ObjectOpenHashMap<>();
        IntMapping function = new IntMapping() {
            @Override
            public @Nullable String get(int key) {
                calls++;
                return null;
            }
        };
        assertNull(FastutilCompat.computeIfAbsent(map, 5, function));
        assertTrue(map.containsKey(5));
        assertNull(FastutilCompat.computeIfAbsent(map, 5, function));
        assertEquals(1, function.calls);
    }

    @Test
    public void computeIfAbsentLongReturnsStoredDefaultWithoutCalling() {
        Long2ObjectMap<String> map = new Long2ObjectOpenHashMap<>();
        map.defaultReturnValue("d");
        map.put(7L, map.defaultReturnValue());
        LongMapping function = new LongMapping();
        assertEquals("d", FastutilCompat.computeIfAbsent(map, 7L, function));
        assertEquals(0, function.calls);
    }

    @Test
    public void getOrDefaultOnlySubstitutesMissingKeys() {
        Object2IntMap<String> map = new Object2IntOpenHashMap<>();
        map.defaultReturnValue(-1);
        map.put("a", 5);
        map.put("b", -1);
        assertEquals(5, FastutilCompat.getOrDefault(map, "a", 9));
        assertEquals(-1, FastutilCompat.getOrDefault(map, "b", 9));
        assertEquals(9, FastutilCompat.getOrDefault(map, "missing", 9));
    }

    @Test
    public void fastIterableReusesEntriesAcrossBothTraversalMethods() {
        Object2ObjectMap<String, Integer> map = new Object2ObjectOpenHashMap<>();
        map.put("a", 1);
        map.put("b", 2);
        ObjectIterable<Object2ObjectMap.Entry<String, Integer>> iterable = FastutilCompat.fastIterable(map);
        ObjectIterator<Object2ObjectMap.Entry<String, Integer>> iterator = iterable.iterator();
        Object2ObjectMap.Entry<String, Integer> first = iterator.next();
        int firstValue = first.getValue();
        Object2ObjectMap.Entry<String, Integer> second = iterator.next();
        assertSame(first, second);
        assertEquals(3, firstValue + second.getValue());

        List<Object2ObjectMap.Entry<String, Integer>> seen = new ArrayList<>();
        iterable.forEach(seen::add);
        assertEquals(2, seen.size());
        assertSame(seen.get(0), seen.get(1));
    }

    @Test
    public void fastIterableFallsBackToTheEntrySet() {
        Object2ObjectMap<String, Integer> wrapped = Object2ObjectMaps.unmodifiable(new Object2ObjectOpenHashMap<>());
        ObjectSet<Object2ObjectMap.Entry<String, Integer>> entries = wrapped.object2ObjectEntrySet();
        assertSame(entries, FastutilCompat.fastIterable(wrapped));
    }

    // Model DFU's lambdas on 7.1.0, where the function interfaces have multiple abstract methods.
    private static class IntMapping extends AbstractInt2ObjectFunction<String> {
        int calls;

        @Override
        public @Nullable String get(int key) {
            calls++;
            return "k" + key;
        }

        @Override
        public boolean containsKey(int key) {
            throw new AssertionError("DFU lambdas only implement get");
        }

        @Override
        public int size() {
            return 0;
        }
    }

    private static class LongMapping extends AbstractLong2ObjectFunction<String> {
        int calls;

        @Override
        public String get(long key) {
            calls++;
            return "v" + key;
        }

        @Override
        public boolean containsKey(long key) {
            throw new AssertionError("DFU lambdas only implement get");
        }

        @Override
        public int size() {
            return 0;
        }
    }
}
