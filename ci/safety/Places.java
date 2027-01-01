package com.atlascompany.aura;

import java.io.File;

/** Stands in for the phone's storage when the safety test runs on a computer. */
final class Places {
    static File home;
    static File home() { return home; }
}
