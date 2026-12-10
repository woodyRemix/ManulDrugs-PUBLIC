package dev.norska.uar.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public class UARRestartEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
