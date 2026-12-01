package dev.pandascript.pandacombat.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class SettingsTest {

    @Test
    void mysqlNeedsItsOwnServerName() {
        assertNotNull(Settings.storageProblem("mysql", "default"));
        assertNull(Settings.storageProblem("mysql", "survival"));
        assertNull(Settings.storageProblem("sqlite", "default"));
    }
}
