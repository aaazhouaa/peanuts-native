package dev.nxnative.android;

/**
 * PEANUTS: the in-game Trainer's search worker (TrainerPanel): a scan is stepped from this thread, one slice per call, so the present thread and the
 * UI never wait for a multi-GB heap. The host keeps the search's state, so a new search (another run id) makes an older worker's next step a no-op and
 * that worker ends. No Activity is held here: closing the page cancels a search still running (the host keeps the candidates found so far).
 */
final class TrainerScan {
    private TrainerScan() {}

    private static volatile int run;
    private static volatile boolean busy;

    /** Starts stepping the host's search (run: Native.trainerStart's id) */
    static void start(int id) {
        run = id;
        busy = true;
        Thread t = new Thread(() -> {
            try {
                while (run == id && Native.trainerStep(id) == 0) { /* one slice of the search */ }
            } catch (Throwable e) {
                android.util.Log.w("peanuts", "trainer: a search step failed: " + e);
            } finally {
                if (run == id) busy = false;
            }
        }, "trainer-scan");
        t.setDaemon(true);
        t.start();
    }

    static int run() { return run; }
    static boolean busy() { return busy; }
}