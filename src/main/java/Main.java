import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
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
            
            // 1. Detect and Extract Redirection Operators (> or 1>)
            String redirectFile = null;
            boolean isRedirect = false;
            for (int i = 0; i < tokens.size(); i++) {
                if (tokens.get(i).equals(">") || tokens.get(i).equals("1>")) {
                    if (i + 1 < tokens.size()) {
                        redirectFile = tokens.get(i + 1);
                        // Remove the filename and the operator token
                        tokens.remove(i + 1);
                        tokens.remove(i);
                        isRedirect = true;
                        break;
                    }
                }
            }

            if (tokens.isEmpty()) continue;
            String command = tokens.get(0);
            
            // 2. Set up output routing for Builtins
            PrintStream outStream = System.out;
            FileOutputStream fos = null;
            if (isRedirect && BUILTINS.contains(command)) {
                try {
                    File outFile = new File(redirectFile);
                    if (!outFile.isAbsolute()) {
                        outFile = new File(currentWorkingDirectory, redirectFile);
                    }
                    if (outFile.getParentFile() != null) {
                        outFile.getParentFile().mkdirs();
                    }
                    fos = new FileOutputStream(outFile);
                    outStream = new PrintStream(fos);
                } catch (Exception e) {
                    System.err.println("Shell error setting up redirection: " + e.getMessage());
                    continue;
                }
            }

            try {
                // 3. Handle Builtins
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
                    outStream.println(output.toString());
                } else if (command.equals("pwd")) {
                    outStream.println(currentWorkingDirectory);
                } else if (command.equals("type")) {
                    if (tokens.size() > 1) {
                        String targetCmd = tokens.get(1);
                        if (BUILTINS.contains(targetCmd)) {
                            outStream.println(targetCmd + " is a shell builtin");
                        } else {
                            String externalPath = getPath(targetCmd);
                            if (externalPath != null) {
                                outStream.println(targetCmd + " is " + externalPath);
                            } else {
                                outStream.println(targetCmd + ": not found");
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
                    // 4. Handle External Commands (with standard error passing through)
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
                            List<String> bashCmd = new ArrayList<>();
                            bashCmd.add("bash");
                            bashCmd.add("-c");
                            bashCmd.add("exec -a \"$1\" \"$2\" \"${@:3}\"");
                            bashCmd.add("bash");       
                            bashCmd.add(command);      
                            bashCmd.add(commandPath);  
                            
                            for (int i = 1; i < tokens.size(); i++) {
                                bashCmd.add(tokens.get(i));
                            }
                            
                            ProcessBuilder pb = new ProcessBuilder(bashCmd);
                            pb.directory(new File(currentWorkingDirectory));
                            
                            // Keep error stream writing directly to user's terminal
                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            
                            if (isRedirect) {
                                File outFile = new File(redirectFile);
                                if (!outFile.isAbsolute()) {
                                    outFile = new File(currentWorkingDirectory, redirectFile);
                                }
                                if (outFile.getParentFile() != null) {
                                    outFile.getParentFile().mkdirs();
                                }
                                pb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }
                            
                            Process process = pb.start();
                            process.waitFor();
                        } catch (Exception e) {
                            System.out.println(command + ": command not found");
                        }
                    } else {
                        System.out.println(command + ": command not found");
                    }
                }
            } finally {
                // Safely clean up file handles for builtins on each loop pass
                if (fos != null) {
                    outStream.close();
                    try { fos.close(); } catch (Exception ignored) {}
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
                if (inDoubleQuotes) {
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