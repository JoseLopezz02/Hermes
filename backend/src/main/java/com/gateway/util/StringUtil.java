package com.gateway.util;

public class StringUtil {

    /** True when the text has at least one character and all of them are digits from 0 to 9. */
    public static boolean isNumeric(String text) {
        if(text == null || text.isEmpty()) return false;

        for(int pos = 0; pos < text.length(); pos++){
            char character = text.charAt(pos);
            // Character.isDigit also accepts digits of other alphabets, which a bank would not read
            if(character < '0' || character > '9') return false;
        }

        return true;
    }
}
