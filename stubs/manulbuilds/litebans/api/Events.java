package litebans.api;

public final class Events {
    private static final Events INSTANCE = new Events();

    private Events() {
    }

    public static Events get() {
        return INSTANCE;
    }

    public void register(Listener listener) {
    }

    public abstract static class Listener {
        public void entryAdded(Entry entry) {
        }
    }
}
