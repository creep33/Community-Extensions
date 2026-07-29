package com.creep33.burpcem.ui;

import java.awt.Font;

/** Font tweaks that stay relative to whatever Burp's theme supplies. */
final class UiFonts {

    private UiFonts() {
    }

    /** One point down, floored, so explanatory text sits below its field. */
    static Font smaller(Font base) {
        if (base == null) {
            return null;
        }
        return base.deriveFont(Math.max(10f, base.getSize2D() - 1f));
    }
}
