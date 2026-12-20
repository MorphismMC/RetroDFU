package net.morphismmc.retrodfu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.common.base.Supplier;
import com.google.common.collect.ImmutableMap;
import com.google.common.reflect.TypeToken;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

public class GuavaCompatTest {

    @Test
    public void buildersAcceptZeroAndRejectNegativeSizeHints() {
        assertTrue(GuavaCompat.listBuilderWithExpectedSize(0).build().isEmpty());
        assertTrue(GuavaCompat.mapBuilderWithExpectedSize(0).build().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> GuavaCompat.listBuilderWithExpectedSize(-1));
        assertThrows(IllegalArgumentException.class, () -> GuavaCompat.mapBuilderWithExpectedSize(-1));
    }

    @Test
    public void buildKeepingLastPreservesOrderAndEarlierSnapshots() {
        ImmutableMap.Builder<String, Integer> builder = GuavaCompat.mapBuilderWithExpectedSize(2);
        builder.put("a", 1).put("b", 2);
        ImmutableMap<String, Integer> original = GuavaCompat.buildKeepingLast(builder);
        builder.put("a", 3);
        ImmutableMap<String, Integer> updated = GuavaCompat.buildKeepingLast(builder);
        builder.put("b", 4);
        assertEquals(ImmutableMap.of("a", 3, "b", 4), GuavaCompat.buildKeepingLast(builder));
        assertEquals(ImmutableMap.of("a", 1, "b", 2), original);
        assertEquals(ImmutableMap.of("a", 3, "b", 2), updated);
        assertEquals(Arrays.asList("a", "b"), new ArrayList<>(updated.keySet()));
    }

    @Test(expected = IllegalArgumentException.class)
    public void toImmutableMapRejectsDuplicateKeys() {
        Stream.of("a", "b").collect(GuavaCompat.toImmutableMap(s -> 1, s -> s));
    }

    @Test(expected = NullPointerException.class)
    @SuppressWarnings("NullAway") // Exercise the collector's runtime null check.
    public void toImmutableMapRejectsNullKeys() {
        Stream.of("a").collect(GuavaCompat.toImmutableMap(s -> null, s -> s));
    }

    @Test(expected = NullPointerException.class)
    @SuppressWarnings("NullAway") // Exercise the collector's runtime null check.
    public void toImmutableMapRejectsNullValues() {
        Stream.of("a").collect(GuavaCompat.toImmutableMap(s -> s, s -> null));
    }

    @Test(expected = IllegalArgumentException.class)
    public void toImmutableMapRejectsDuplicatesAcrossPartitions() {
        Stream.of("a", "b", "c", "a").parallel().collect(GuavaCompat.toImmutableMap(s -> s, String::length));
    }

    @Test
    public void toImmutableMapCombinesPartitionsInEncounterOrder() {
        Map<String, Integer> map =
                Stream.of("zzz", "a", "mm").parallel().collect(GuavaCompat.toImmutableMap(s -> s, String::length));
        assertEquals(ImmutableMap.of("zzz", 3, "a", 1, "mm", 2), map);
        assertEquals(Arrays.asList("zzz", "a", "mm"), new ArrayList<>(map.keySet()));
    }

    @Test
    public void memoizeRetriesAfterTheDelegateThrows() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<Integer> supplier = GuavaCompat.memoize(() -> {
            if (calls.incrementAndGet() == 1) throw new IllegalStateException("first call fails");
            return 7;
        });
        assertThrows(IllegalStateException.class, supplier::get);
        assertEquals(Integer.valueOf(7), supplier.get());
        assertEquals(2, calls.get());
    }

    @Test
    public void memoizeSharesOneLazyResultAcrossSupplierInterfaces() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<Integer> supplier = GuavaCompat.memoize(calls::incrementAndGet);
        assertSame(supplier, GuavaCompat.memoize(supplier));
        assertEquals(0, calls.get());
        assertEquals(Integer.valueOf(1), supplier.get());
        assertEquals(Integer.valueOf(1), ((java.util.function.Supplier<?>) supplier).get());
        assertEquals(1, calls.get());
    }

    @Test
    public void memoizeCachesNull() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<@Nullable Integer> supplier = GuavaCompat.memoize(() -> {
            calls.incrementAndGet();
            return null;
        });
        assertNull(supplier.get());
        assertNull(supplier.get());
        assertEquals(1, calls.get());
    }

    @Test
    public void isSupertypeOfMatchesTypeToken() {
        TypeToken<Object> object = TypeToken.of(Object.class);
        TypeToken<String> string = TypeToken.of(String.class);
        assertTrue(GuavaCompat.isSupertypeOf(object, string));
        assertTrue(GuavaCompat.isSupertypeOf(string, string));
        assertFalse(GuavaCompat.isSupertypeOf(string, object));
    }
}
