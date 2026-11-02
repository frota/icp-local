package io.github.frota.pkilocal.feature.demo;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Swing-independent example. Replace the calculation with a real use case. */
public final class DemoService {

    public DemoResult execute(DemoRequest request, BooleanSupplier cancelled, IntConsumer progress) {
        long total = 0;
        checkCancellation(cancelled);
        progress.accept(0);
        for (int step = 1; step <= request.steps(); step++) {
            checkCancellation(cancelled);
            try {
                // Simulates latency to make progress and cancellation observable
                Thread.sleep(75);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Demo interrupted");
            }
            checkCancellation(cancelled);
            total += step;
            progress.accept(step * 100 / request.steps());
        }
        return new DemoResult(request.name(), request.steps(), total);
    }

    private static void checkCancellation(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Demo cancelled");
        }
    }

}
