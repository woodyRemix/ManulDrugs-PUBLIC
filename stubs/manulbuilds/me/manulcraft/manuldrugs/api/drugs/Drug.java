package me.manulcraft.manuldrugs.api.drugs;

public interface Drug {
    String getId();

    default int getEffectDuration() {
        return 200;
    }
}
