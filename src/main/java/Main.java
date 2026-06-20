import java.io.File;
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
            
            // 1. Handle Builtins
            if (command.equals("exit")) {
                if (tokens.size() > 1 && tokens.get(1).equals("0")) {
                    System.exit(0);
                }
                System.exit(0); 
            } else if (command.equals("echo")) {
                StringBuilder output = new StringBuilder();
                for (int i = 1; i < tokens.size(); i++) {
                    output.append(tokens.get(i));
                    if (i < tokens.size() - 1) {
                        output.append(" ");
                    }
                }
                System.out.println(output.toString());
            } else {
                // 2. Handle External Commands (like cat, ls, etc.)
                String commandPath = getPath(command);
                if (commandPath != null) {
                    try {
                        // Replace the command token with its full absolute path
                        tokens.set(0, commandPath);
                        ProcessBuilder pb = new ProcessBuilder(tokens);
                        pb.inheritIO();
                        Process process = pb.start();
                        process.waitFor();
                    } catch (Exception e) {
                        System.out.println(command + ": command not found");
                    }
                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }
    }

    // Helper method to look up commands in the system PATH environment variable
    private static String getPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }
        
        String[] directories = pathEnv.split(":");
        for (String dir : directories) {
            File file = new File(dir, command);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    // Your working argument parser from the previous step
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