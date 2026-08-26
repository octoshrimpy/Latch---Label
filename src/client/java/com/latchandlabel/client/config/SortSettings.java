package com.latchandlabel.client.config;

import com.latchandlabel.client.sort.SortMethod;

/** Runtime settings for brush group sorting. */
public final class SortSettings {
    private static SortMethod sortMethod = SortMethod.REGISTRY_ID;

    private SortSettings() {
    }

    public static SortMethod sortMethod() {
        return sortMethod;
    }

    public static void setSortMethod(SortMethod method) {
        sortMethod = method == null ? SortMethod.REGISTRY_ID : method;
    }
}
