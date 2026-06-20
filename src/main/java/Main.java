private static List<String> tokenize(String input) {

    List<String> tokens = new ArrayList<>();
    StringBuilder current = new StringBuilder();

    boolean inSingleQuotes = false;
    boolean inDoubleQuotes = false;

    for (int i = 0; i < input.length(); i++) {
        char ch = input.charAt(i);

        if (!inSingleQuotes && !inDoubleQuotes && ch == '\\') {
            if (i + 1 < input.length()) {
                current.append(input.charAt(++i));
            }
            continue;
        }

        if (ch == '\'' && !inDoubleQuotes) {
            inSingleQuotes = !inSingleQuotes;
            continue;
        }

        if (ch == '"' && !inSingleQuotes) {
            inDoubleQuotes = !inDoubleQuotes;
            continue;
        }

        if (Character.isWhitespace(ch)
                && !inSingleQuotes
                && !inDoubleQuotes) {

            if (!current.isEmpty()) {
                tokens.add(current.toString());
                current.setLength(0);
            }
        } else {
            current.append(ch);
        }
    }

    if (!current.isEmpty()) {
        tokens.add(current.toString());
    }

    return tokens;
}