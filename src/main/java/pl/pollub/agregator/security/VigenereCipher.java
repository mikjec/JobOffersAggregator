package pl.pollub.agregator.security;

public final class VigenereCipher {

    private VigenereCipher() {
    }

    public static String encrypt(String text, String key) {
        return transform(text, key, true);
    }

    public static String decrypt(String text, String key) {
        return transform(text, key, false);
    }

    private static String transform(String text, String key, boolean encrypt) {
        if (text == null || key == null || key.isEmpty()) {
            return text;
        }

        String normalizedKey = key.replaceAll("[^a-zA-Z]", "").toUpperCase();
        if (normalizedKey.isEmpty()) {
            return text;
        }

        StringBuilder result = new StringBuilder(text.length());
        int keyIndex = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                int shift = normalizedKey.charAt(keyIndex % normalizedKey.length()) - 'A';
                int offset = encrypt ? (c - 'A' + shift) % 26 : (c - 'A' - shift + 26) % 26;
                result.append((char) ('A' + offset));
                keyIndex++;
            } else if (c >= 'a' && c <= 'z') {
                int shift = normalizedKey.charAt(keyIndex % normalizedKey.length()) - 'A';
                int offset = encrypt ? (c - 'a' + shift) % 26 : (c - 'a' - shift + 26) % 26;
                result.append((char) ('a' + offset));
                keyIndex++;
            } else {
                result.append(c);
            }
        }

        return result.toString();
    }
}
