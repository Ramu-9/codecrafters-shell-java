import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd");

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
                System.out.println(currentWorkingDirectory);
            } else if (command.equals("type")) {
                if (tokens.size() > 1) {
                    String targetCmd = tokens.get(1);
                    if (BUILTINS.contains(targetCmd)) {
                        System.out.println(targetCmd + " is a shell builtin");
                    } else {
                        String externalPath = getPath(targetCmd);
                        if (externalPath != null) {
                            System.out.println(targetCmd + " is " + externalPath);
                        } else {
                            System.out.println(targetCmd + ": not found");
                        }
                    }
                }
            } else if (command.equals("cd")) {
                String targetPath = (tokens.size() > 1) ? tokens.get(1) : System.getenv("HOME");
                if (targetPath.equals("~")) {
                    targetPath = System.getenv("HOME");
                }
                
                File targetDir = new File(targetPath);
                if (!targetDir.isAbsolute()) {
                    targetDir = new File(currentWorkingDirectory, targetPath);
                }
                
                try {
                    if (targetDir.exists() && targetDir.isDirectory()) {
                        currentWorkingDirectory = targetDir.getCanonicalPath();
                    } else {
                        System.out.println("cd: " + targetPath + ": No such file or directory");
                    }
                } catch (Exception e) {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            } else {
                // 2. Handle External Commands (including quoted executables)
                String commandPath = null;
                if (command.contains("/")) {
                    File file = new File(command);
                    if (!file.isAbsolute()) {
                        file = new File(currentWorkingDirectory, command);
                    }
                    if (file.exists() && file.isFile() && file.canExecute()) {
                        commandPath = file.getAbsolutePath();
                    }
                } else {
                    commandPath = getPath(command);
                }

                if (commandPath != null) {
                    try {
                        // Use bash exec -a to set the program name (argv[0]) to exactly what 
                        // the user typed, while executing the absolute target binary path cleanly.
                        List<String> bashCmd = new ArrayList<>();
                        bashCmd.add("bash");
                        bashCmd.add("-c");
                        bashCmd.add("exec -a \"$1\" \"$2\" \"${@:3}\"");
                        bashCmd.add("bash");       // $0 for bash script context
                        bashCmd.add(command);      // $1 -> Passed to exec -a as custom argv[0]
                        bashCmd.add(commandPath);  // $2 -> Path to the target binary executable
                        
                        // Append remaining command arguments ($3, $4, ...)
                        for (int i = 1; i < tokens.size(); i++) {
                            bashCmd.add(tokens.get(i));
                        }
                        
                        ProcessBuilder pb = new ProcessBuilder(bashCmd);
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
            } else if (c == '\\') {
                if (inSingleQuotes) {
                    currentToken.append(c);
                } else if (inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            isEscaped = true;
                        } else {
                            currentToken.append(c);
                        }
                    } else {
                        currentToken.append(c);
                    }
                } else {
                    isEscaped = true;
                }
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