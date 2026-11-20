package io.github.frota.pkilocal.feature.demo;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DemoServiceTest {

    private final DemoService service = new DemoService();

    @Test
    void validatesAndNormalizesInput() {
        assertThrows(IllegalArgumentException.class, () -> new DemoRequest(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new DemoRequest("  ", 1));
        assertThrows(IllegalArgumentException.class, () -> new DemoRequest("Teste", 0));
        assertThrows(IllegalArgumentException.class, () -> new DemoRequest("Teste", 101));
        assertEquals("Teste", new DemoRequest("  Teste  ", 1).name());
        assertDoesNotThrow(() -> new DemoRequest("Teste", 100));
    }

    @Test
    void producesResultAndOrderedProgress() {
        List<Integer> progress = new ArrayList<>();
        DemoResult result = service.execute(new DemoRequest("Teste", 3), () -> false, progress::add);
        assertEquals(new DemoResult("Teste", 3, 6), result);
        assertEquals(List.of(0, 33, 66, 100), progress);
    }

    @Test
    void cancelsBeforeStarting() {
        assertThrows(CancellationException.class,
                () -> service.execute(new DemoRequest("Teste", 3), () -> true, value -> fail("Cancelled operation must not publish progress")));
    }

    @Test
    void cancelsBetweenStepsWithoutPublishingCompletion() {
        AtomicBoolean cancelled = new AtomicBoolean();
        List<Integer> progress = new ArrayList<>();
        assertThrows(CancellationException.class, () -> service.execute(new DemoRequest("Teste", 3), cancelled::get, value -> {
            progress.add(value);
            if (value > 0) {
                cancelled.set(true);
            }
        }));
        assertEquals(List.of(0, 33), progress);
    }

    @Test
    void interruptionTerminatesWorkerAndPreservesInterruptFlag() throws InterruptedException {
        AtomicReference<Throwable> outcome = new AtomicReference<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread thread = new Thread(() -> {
            try {
                service.execute(new DemoRequest("Teste", 100), () -> false, value -> {
                });
                outcome.set(new AssertionError("Expected cancellation"));
            } catch (Throwable ex) {
                outcome.set(ex);
                interrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        thread.start();
        thread.interrupt();
        thread.join(2000);
        assertFalse(thread.isAlive());
        assertInstanceOf(CancellationException.class, outcome.get());
        assertTrue(interrupted.get());
    }

}
