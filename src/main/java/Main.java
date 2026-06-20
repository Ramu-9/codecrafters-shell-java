private static List<String> parseCommand(String input) {
    List<String> tokens = new ArrayList<>();
    StringBuilder current = new StringBuilder();

    boolean inSingleQuotes = false;
    boolean inDoubleQuotes = false;

    for (int i = 0; i < input.length(); i++) {
        char ch = input.charAt(i);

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

            if (current.length() > 0) {
                tokens.add(current.toString());
                current.setLength(0);
            }
        } else {
            current.append(ch);
        }
    }

    if (current.length() > 0) {
        tokens.add(current.toString());
    }

    return tokens;
}