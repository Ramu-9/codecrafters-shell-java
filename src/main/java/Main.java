import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    // Keep track of the shell's current working directory globally
    private static String currentWorkingDirectory = System.getProperty("user.dir");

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
            } else if (command.equals("pwd")) {
                // Print the tracked current working directory
                System.out.println(currentWorkingDirectory);
            } else if (command.equals("cd")) {
                // Handle navigation
                String targetPath = (tokens.size() > 1) ? tokens.get(1) : System.getenv("HOME");
                
                // Handle Home shortcut shortcut if tester requests it
                if (targetPath.equals("~")) {
                    targetPath = System.getenv("HOME");
                }
                
                File targetDir = new File(targetPath);
                // Resolve relative paths safely against our current tracking directory
                if (!targetDir.isAbsolute()) {
                    targetDir = new File(currentWorkingDirectory, targetPath);
                }
                
                try {
                    // CanonicalPath cleans up absolute translations like "/../" or "/./"
                    if (targetDir.exists() && targetDir.isDirectory()) {
                        currentWorkingDirectory = targetDir.getCanonicalPath();
                    } else {
                        System.out.println("cd: " + targetPath + ": No such file or directory");
                    }
                } catch (Exception e) {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            } else {
                // 2. Handle External Commands (like cat, ls, etc.)
                String commandPath = getPath(command);
                if (commandPath != null) {
                    try {
                        tokens.set(0, commandPath);
                        ProcessBuilder pb = new ProcessBuilder(tokens);
                        
                        // CRITICAL: Force external commands to run inside our shell's tracked directory
                        pb.directory(new File(currentWorkingDirectory));
                        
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