package com.example.tvappinstaller;

import android.text.InputFilter;

final class ConnectionInputValidator {
    private ConnectionInputValidator() {
    }

    static InputFilter ipv4Filter() {
        return (source, start, end, dest, dstart, dend) -> {
            for (int i = start; i < end; i++) {
                char character = source.charAt(i);
                if ((character < '0' || character > '9') && character != '.') {
                    return "";
                }
            }
            return null;
        };
    }

    static boolean isValidIpv4(String value) {
        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3) {
                return false;
            }
            try {
                int number = Integer.parseInt(octet);
                if (number < 0 || number > 255) {
                    return false;
                }
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }
}
