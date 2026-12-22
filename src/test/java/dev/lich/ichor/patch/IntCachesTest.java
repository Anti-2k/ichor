package dev.lich.ichor.patch;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The biome layers' arrays: none handed out twice at once, whatever other threads do. */
class IntCachesTest {
    @Test
    void anArrayIsOneThreadsUntilItsReset() throws InterruptedException {
        IntCaches.reset();
        int[] small = IntCaches.get(100);
        int[] large = IntCaches.get(1000);
        Arrays.fill(small, 7);
        Arrays.fill(large, 7);
        Thread other = new Thread(() -> {
            for (int i = 0; i < 50; i++) {
                IntCaches.reset();
                for (int j = 0; j < 10; j++) {
                    Arrays.fill(IntCaches.get(100), 1);
                    Arrays.fill(IntCaches.get(1000), 1);
                }
            }
        });
        other.start();
        other.join();
        assertTrue(Arrays.stream(small).allMatch(i -> i == 7));
        assertTrue(Arrays.stream(large).allMatch(i -> i == 7));
    }

    @Test
    void arraysAreLargeEnoughAndDistinct() {
        for (int round = 0; round < 5; round++) {
            IntCaches.reset();
            Set<int[]> given = Collections.newSetFromMap(new IdentityHashMap<>());
            int[] sizes = {1, 256, 257, 300, 5000, 257, 10, 4000};
            for (int size : sizes) {
                int[] array = IntCaches.get(size);
                assertTrue(array.length >= size);
                given.add(array);
            }
            assertEquals(sizes.length, given.size());
        }
    }
}
