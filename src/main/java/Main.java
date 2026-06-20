import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;
            
            List<String> tokens = parseArguments(input);
            
            if (tokens.isEmpty()) continue;
            
            String command = tokens.get(0);
            
            // Handle the echo command properly
            if (command.equals("echo")) {
                StringBuilder output = new StringBuilder();
                for (int i = 1; i < tokens.size(); i++) {
                    output.append(tokens.get(i));
                    if (i < tokens.size() - 1) {
                        output.append(" ");
                    }
                }
                System.out.println(output.toString());
            } else if (command.equals("exit")) {
                // Assuming you have an exit command handling from previous stages
                if (tokens.size() > 1 && tokens.get(1).equals("0")) {
                    System.exit(0);
                }
                System.exit(0); 
            } else {
                // Fallback for other commands or handling invalid commands
                System.out.println(command + ": command not found");
            }
        }
    }

    public static List<String> parseArguments(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentToken = new StringBuilder();
        
        boolean isEscaped = false;
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (isEscaped) {
                currentToken.append(c);
                isEscaped = false;
            } else if (c == '\\' && !inSingleQuotes) {
                isEscaped = true;
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
            } else if (c == '\"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
            } else if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                if (currentToken.length() > 0) {
                    args.add(currentToken.toString());
                    currentToken.setLength(0);
                }
            } else {
                currentToken.append(c);
            }
        }

        if (currentToken.length() > 0) {
            args.add(currentToken.toString());
        }

        return args;
    }
}