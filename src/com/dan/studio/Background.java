package com.dan.studio;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

import javax.swing.SwingWorker;

import com.dan.layer.LayerLoader;

/**
 * Rechnet für ein Fenster im Hintergrund. Ein neuer Auftrag bricht den vorigen
 * ab, dessen Ergebnis kommt dann nicht mehr an. Aufgerufen und beantwortet wird
 * im Oberflächen-Thread.
 */
final class Background<T> {

    interface Task<T> {
        /** @return das Ergebnis oder {@code null}, wenn abgebrochen */
        T run(BooleanSupplier cancelled, DoubleConsumer progress) throws Exception;
    }

    private SwingWorker<T, Void> worker;

    /**
     * @param failed   bekommt den Grund, wenn es nicht ging
     * @param progress bekommt Prozent, 0 bis 100
     */
    void run(Task<T> task, Consumer<T> done, Consumer<String> failed, IntConsumer progress) {
        cancel();
        SwingWorker<T, Void> mine = new SwingWorker<>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.run(this::isCancelled, p -> setProgress((int) (100 * Math.max(0, Math.min(1, p)))));
            }

            @Override
            protected void done() {
                if (worker != this || isCancelled()) {
                    return;
                }
                try {
                    T result = get();
                    if (result != null) {
                        done.accept(result);
                    }
                } catch (CancellationException ex) {
                    // ein anderer Auftrag ist an der Reihe
                } catch (Exception ex) {
                    failed.accept(LayerLoader.reason(ex));
                }
            }
        };
        mine.addPropertyChangeListener(e -> {
            if ("progress".equals(e.getPropertyName()) && worker == mine && !mine.isDone()) {
                progress.accept((Integer) e.getNewValue());
            }
        });
        worker = mine;
        mine.execute();
    }

    void cancel() {
        if (worker != null) {
            worker.cancel(false);
            worker = null;
        }
    }

    boolean isBusy() { return worker != null && !worker.isDone(); }
}
