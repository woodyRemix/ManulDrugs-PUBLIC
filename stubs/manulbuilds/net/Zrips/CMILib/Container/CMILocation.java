package net.Zrips.CMILib.Container;

import org.bukkit.Location;

public class CMILocation {
    public CMILocation(Location location) {
    }

    public static CMILocation from(Location location) {
        return new CMILocation(location);
    }

    public Location getLoc() {
        return null;
    }
}
