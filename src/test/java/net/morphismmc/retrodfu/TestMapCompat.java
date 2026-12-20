package net.morphismmc.retrodfu;

import com.google.common.collect.ImmutableMap;

// CodecTests needs seven pairs, but Guava 17's ImmutableMap.of stops at five.
public final class TestMapCompat {
    private TestMapCompat() {}

    @Stub(staticOwner = ImmutableMap.class)
    public static ImmutableMap<Object, Object> of(
            Object k1,
            Object v1,
            Object k2,
            Object v2,
            Object k3,
            Object v3,
            Object k4,
            Object v4,
            Object k5,
            Object v5,
            Object k6,
            Object v6,
            Object k7,
            Object v7) {
        return ImmutableMap.builder()
                .put(k1, v1)
                .put(k2, v2)
                .put(k3, v3)
                .put(k4, v4)
                .put(k5, v5)
                .put(k6, v6)
                .put(k7, v7)
                .build();
    }
}
