package io.github.frota.pkilocal.ui;

import java.text.MessageFormat;
import java.util.ResourceBundle;

public final class Messages {

    private static final ResourceBundle BUNDLE = ResourceBundle.getBundle("io.github.frota.pkilocal.messages");

    private Messages() {
    }

    public static String text(String key, Object... arguments) {
        return MessageFormat.format(BUNDLE.getString(key), arguments);
    }

}
