import java.util.ArrayList;
import java.util.List;

public class ShellParser {

    public static List<String> parseArguments(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentToken = new StringBuilder();
        
        boolean isEscaped = false;
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (isEscaped) {
                // If the previous char was a \, treat this char as a literal
                currentToken.append(c);
                isEscaped = false;
            } else if (c == '\\' && !inSingleQuotes) {
                // Set escape flag (unless inside single quotes where \ is literal)
                isEscaped = true;
            } else if (c == '\'' && !inDoubleQuotes) {
                // Toggle single quote state
                inSingleQuotes = !inSingleQuotes;
            } else if (c == '\"' && !inSingleQuotes) {
                // Toggle double quote state
                inDoubleQuotes = !inDoubleQuotes;
            } else if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                // Token delimiter: add current token to list if not empty
                if (currentToken.length() > 0) {
                    args.add(currentToken.toString());
                    currentToken.setLength(0);
                }
            } else {
                // Regular character
                currentToken.append(c);
            }
        }

        // Add the last token if it exists
        if (currentToken.length() > 0) {
            args.add(currentToken.toString());
        }

        return args;
    }

    public static void main(String[] args) {
        // Example test
        String input = "echo multiple \\ \\ \\ \\ spaces";
        List<String> tokens = parseArguments(input);
        System.out.println(tokens);
    }
}