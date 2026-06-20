import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd");

    public static void main(String[] args) {
        // Set terminal driver to raw/non-canonical mode so tabs are delivered instantly
        try {
            ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c", "stty -echo -icanon min 1 < /dev/tty");
            pb.start().waitFor();
        } catch (Exception e) {
            // Fallback for non-TTY testing runner environments
        }

        System.out.print("$ ");
        System.out.flush();

        StringBuilder inputBuilder = new StringBuilder();
        boolean lastWasCr = false;

        try {
            while (true) {
                int code = System.in.read();
                if (code == -1) break;
                char c = (char) code;

                if (c == '\r') {
                    lastWasCr = true;
                    System.out.print("\r\n");
                    System.out.flush();
                    processAndExecute(inputBuilder.toString());
                    inputBuilder.setLength(0);
                    System.out.print("$ ");
                    System.out.flush();
                } else if (c == '\n') {
                    if (lastWasCr) {
                        lastWasCr = false; // Collapse CRLF pairs smoothly
                    } else {
                        System.out.print("\r\n");
                        System.out.flush();
                        processAndExecute(inputBuilder.toString());
                        inputBuilder.setLength(0);
                        System.out.print("$ ");
                        System.out.flush();
                    }
                } else if (c == '\t') {
                    lastWasCr = false;
                    String currentInput = inputBuilder.toString();
                    
                    // Filter down list matching prefixes
                    List<String> matches = new ArrayList<>();
                    for (String builtin : BUILTINS) {
                        if (builtin.startsWith(currentInput)) {
                            matches.add(builtin);
                        }
                    }
                    
                    // If exactly one match is found, autocomplete it with a trailing space
                    if (matches.size() == 1) {
                        String completion = matches.get(0).substring(currentInput.length()) + " ";
                        inputBuilder.append(completion);
                        System.out.print(completion);
                        System.out.flush();
                    }
                } else if (code == 127 || c == '\b') {
                    lastWasCr = false;
                    if (inputBuilder.length() > 0) {
                        inputBuilder.deleteCharAt(inputBuilder.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                } else {
                    lastWasCr = false;
                    inputBuilder.append(c);
                    System.out.print(c);
                    System.out.flush();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        List<String> tokens = parseArguments(input);
        if (tokens.isEmpty()) return;

        // 1. Detect and Extract Redirection & Append Operators
        String redirectFile = null;
        boolean isRedirect = false;
        boolean isAppend = false;
        
        String redirectStderrFile = null;
        boolean isRedirectStderr = false;
        boolean isAppendStderr = false;

        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (token.equals(">") || token.equals("1>")) {
                if (i + 1 < tokens.size()) {
                    redirectFile = tokens.get(i + 1);
                    tokens.remove(i + 1);
                    tokens.remove(i);
                    isRedirect = true;
                    isAppend = false;
                    i--;
                }
            } else if (token.equals(">>") || token.equals("1>>")) {
                if (i + 1 < tokens.size()) {
                    redirectFile = tokens.get(i + 1);
                    tokens.remove(i + 1);
                    tokens.remove(i);
                    isRedirect = true;
                    isAppend = true;
                    i--;
                }
            } else if (token.equals("2>")) {
                if (i + 1 < tokens.size()) {
                    redirectStderrFile = tokens.get(i + 1);
                    tokens.remove(i + 1);
                    tokens.remove(i);
                    isRedirectStderr = true;
                    isAppendStderr = false;
                    i--;
                }
            } else if (token.equals("2>>")) {
                if (i + 1 < tokens.size()) {
                    redirectStderrFile = tokens.get(i + 1);
                    tokens.remove(i + 1);
                    tokens.remove(i);
                    isRedirectStderr = true;
                    isAppendStderr = true;
                    i--;
                }
            }
        }

        if (tokens.isEmpty()) return;
        String command = tokens.get(0);
        
        // 2. Set up dynamic output routing streams for Builtins
        PrintStream outStream = System.out;
        PrintStream errStream = System.err;
        FileOutputStream fosOut = null;
        FileOutputStream fosErr = null;
        
        if (isRedirect && BUILTINS.contains(command)) {
            try {
                File outFile = new File(redirectFile);
                if (!outFile.isAbsolute()) {
                    outFile = new File(currentWorkingDirectory, redirectFile);
                }
                if (outFile.getParentFile() != null) {
                    outFile.getParentFile().mkdirs();
                }
                fosOut = new FileOutputStream(outFile, isAppend);
                outStream = new PrintStream(fosOut);
            } catch (Exception e) {
                System.err.println("Shell error setting up stdout redirection: " + e.getMessage());
                return;
            }
        }

        if (isRedirectStderr && BUILTINS.contains(command)) {
            try {
                File errFile = new File(redirectStderrFile);
                if (!errFile.isAbsolute()) {
                    errFile = new File(currentWorkingDirectory, redirectStderrFile);
                }
                if (errFile.getParentFile() != null) {
                    errFile.getParentFile().mkdirs();
                }
                fosErr = new FileOutputStream(errFile, isAppendStderr);
                errStream = new PrintStream(fosErr);
            } catch (Exception e) {
                System.err.println("Shell error setting up stderr redirection: " + e.getMessage());
                return;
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
                        errStream.println("cd: " + targetPath + ": No such file or directory");
                    }
                } catch (Exception e) {
                    errStream.println("cd: " + targetPath + ": No such file or directory");
                }
            } else {
                // 4. Handle External Commands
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
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        
                        if (isRedirect) {
                            File outFile = new File(redirectFile);
                            if (!outFile.isAbsolute()) {
                                outFile = new File(currentWorkingDirectory, redirectFile);
                            }
                            if (outFile.getParentFile() != null) {
                                outFile.getParentFile().mkdirs();
                            }
                            if (isAppend) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }
                        
                        if (isRedirectStderr) {
                            File errFile = new File(redirectStderrFile);
                            if (!errFile.isAbsolute()) {
                                errFile = new File(currentWorkingDirectory, redirectStderrFile);
                            }
                            if (errFile.getParentFile() != null) {
                                errFile.getParentFile().mkdirs();
                            }
                            if (isAppendStderr) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.to(errFile));
                            }
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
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
            if (fosOut != null) {
                outStream.close();
                try { fosOut.close(); } catch (Exception ignored) {}
            }
            if (fosErr != null) {
                errStream.close();
                try { fosErr.close(); } catch (Exception ignored) {}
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
        boolean tokenStarted = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (isEscaped) {
                currentToken.append(c);
                isEscaped = false;
                tokenStarted = true;
            } else if (c == '\\' && !inSingleQuotes) {
                if (inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            isEscaped = true;
                        } else {
                            currentToken.append(c);
                            tokenStarted = true;
                        }
                    } else {
                        currentToken.append(c);
                        tokenStarted = true;
                    }
                } else {
                    isEscaped = true;
                }
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                tokenStarted = true;
            } else if (c == '\"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                tokenStarted = true;
            } else if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                if (tokenStarted) {
                    args.add(currentToken.toString());
                    currentToken.setLength(0);
                    tokenStarted = false;
                }
            } else {
                currentToken.append(c);
                tokenStarted = true;
            }
        }

        if (tokenStarted) {
            args.add(currentToken.toString());
        }

        return args;
    }
}