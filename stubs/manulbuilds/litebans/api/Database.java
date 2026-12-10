package litebans.api;

import java.util.UUID;

public final class Database {
    private static final Database INSTANCE = new Database();

    private Database() {
    }

    public static Database get() {
        return INSTANCE;
    }

    public boolean isPlayerMuted(UUID uuid, String ip) {
        return false;
    }
}
