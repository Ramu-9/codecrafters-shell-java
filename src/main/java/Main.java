import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd", "complete", "jobs", "fg", "history");
    
    private static final Map<String, String> completionSpecs = new HashMap<>();
    private static final List<Job> activeJobs = new ArrayList<>();
    private static final List<String> historyList = new ArrayList<>();
    private static int historyIndex = -1;

    static class Job {
        int id;
        Process process; 
        String command;  
        String status;

        Job(int id, Process process, String command, String status) {
            this.id = id;
            this.process = process;
            this.command = command;
            this.status = status;
        }
    }

    public static void main(String[] args) {
        try {
            new ProcessBuilder("/bin/sh", "-c", "stty -icanon -echo < /dev/tty").start().waitFor();
        } catch (Exception ignored) {}

        System.out.print("$ ");
        System.out.flush();

        StringBuilder inputBuilder = new StringBuilder();

        try {
            while (true) {
                int code = System.in.read();
                if (code == -1) break;

                // Handle escape sequences (arrow keys)
                if (code == 27) { // ESC
                    int code2 = System.in.read();
                    if (code2 == 91) { // '['
                        int code3 = System.in.read();
                        if (code3 == 65) { // UP ARROW
                            handleUpArrow(inputBuilder);
                        } else if (code3 == 66) { // DOWN ARROW
                            handleDownArrow(inputBuilder);
                        }
                    }
                    continue;
                }

                if (code == '\r' || code == '\n') {
                    System.out.print("\n");
                    System.out.flush();
                    
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    historyIndex = -1; // Reset history navigation
                    
                    if (!inputLine.trim().isEmpty()) {
                        historyList.add(inputLine.trim());
                    }
                    
                    processAndExecute(inputLine);
                    reapJobs(System.out, false);
                    
                    System.out.print("$ ");
                    System.out.flush();
                } else if (code == 127 || code == '\b') {
                    if (inputBuilder.length() > 0) {
                        inputBuilder.deleteCharAt(inputBuilder.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                } else {
                    inputBuilder.append((char) code);
                    System.out.print((char) code);
                    System.out.flush();
                }
            }
        } catch (Exception e) { e.printStackTrace(); }
    }

    private static void handleUpArrow(StringBuilder inputBuilder) {
        if (historyList.isEmpty()) return;
        
        if (historyIndex == -1) {
            historyIndex = historyList.size() - 1;
        } else if (historyIndex > 0) {
            historyIndex--;
        }
        
        clearCurrentLine(inputBuilder);
        String historyCommand = historyList.get(historyIndex);
        inputBuilder.append(historyCommand);
        System.out.print(historyCommand);
        System.out.flush();
    }

    private static void handleDownArrow(StringBuilder inputBuilder) {
        if (historyList.isEmpty() || historyIndex == -1) return;
        
        if (historyIndex < historyList.size() - 1) {
            historyIndex++;
            clearCurrentLine(inputBuilder);
            String historyCommand = historyList.get(historyIndex);
            inputBuilder.append(historyCommand);
            System.out.print(historyCommand);
        } else {
            historyIndex = -1;
            clearCurrentLine(inputBuilder);
        }
        System.out.flush();
    }

    private static void clearCurrentLine(StringBuilder inputBuilder) {
        int len = inputBuilder.length();
        for (int i = 0; i < len; i++) {
            System.out.print("\b \b");
        }
        inputBuilder.setLength(0);
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        // ---------- Pipeline handling ----------
        if (input.contains("|")) {
            // Split by pipe symbol, discarding empty segments (should not happen)
            String[] pipeSegments = input.split("\\|");
            List<List<String>> commandLists = new ArrayList<>();
            for (String seg : pipeSegments) {
                String trimmed = seg.trim();
                if (trimmed.isEmpty()) {
                    System.out.println("syntax error: unexpected token `|'");
                    return;
                }
                List<String> tokens = new ArrayList<>(Arrays.asList(trimmed.split("\\s+")));
                commandLists.add(tokens);
            }
            
            // Build ProcessBuilder list
            List<ProcessBuilder> pbs = new ArrayList<>();
            for (List<String> cmdTokens : commandLists) {
                ProcessBuilder pb = new ProcessBuilder(cmdTokens);
                pbs.add(pb);
            }

            // The final command's output must go to the terminal (inherit)
            pbs.get(pbs.size() - 1).redirectOutput(ProcessBuilder.Redirect.INHERIT);
            
            try {
                List<Process> processes = ProcessBuilder.startPipeline(pbs);
                // Wait for the last process to finish
                processes.get(processes.size() - 1).waitFor();
                // Clean up remaining processes
                for (int i = 0; i < processes.size() - 1; i++) {
                    try {
                        processes.get(i).waitFor();
                    } catch (InterruptedException ignored) {}
                }
            } catch (IOException | InterruptedException e) {
                System.out.println("pipeline error: " + e.getMessage());
            }
            return;
        }
        // -------------------------------------------
        
        // Normal (non-pipe) command execution
        List<String> tokens = new ArrayList<>(Arrays.asList(input.split("\\s+")));
        String command = tokens.get(0);

        if (BUILTINS.contains(command)) {
            executeBuiltin(tokens, System.out, System.err);
        } else {
            String commandPath = getPath(command);
            if (commandPath != null) {
                try {
                    ProcessBuilder pb = new ProcessBuilder(tokens);
                    pb.inheritIO();
                    pb.start().waitFor();
                } catch (Exception e) {
                    System.out.println(command + ": command not found");
                }
            } else {
                System.out.println(command + ": command not found");
            }
        }
    }

    private static void executeBuiltin(List<String> tokens, PrintStream out, PrintStream err) {
        String command = tokens.get(0);
        if (command.equals("echo")) {
            out.println(String.join(" ", tokens.subList(1, tokens.size())));
        } else if (command.equals("pwd")) {
            out.println(currentWorkingDirectory);
        } else if (command.equals("history")) {
            int limit = historyList.size();
            if (tokens.size() > 1) {
                try {
                    limit = Integer.parseInt(tokens.get(1));
                } catch (NumberFormatException ignored) {}
            }
            int start = Math.max(0, historyList.size() - limit);
            for (int i = start; i < historyList.size(); i++) {
                out.println(String.format("%5d %s", (i + 1), historyList.get(i)));
            }
        } else if (command.equals("cd")) {
            String path = tokens.size() > 1 ? tokens.get(1) : System.getenv("HOME");
            File dir = new File(path.equals("~") ? System.getenv("HOME") : path);
            if (!dir.isAbsolute()) dir = new File(currentWorkingDirectory, path);
            if (dir.exists() && dir.isDirectory()) {
                try { currentWorkingDirectory = dir.getCanonicalPath(); } catch (Exception ignored) {}
            } else {
                err.println("cd: " + path + ": No such file or directory");
            }
        } else if (command.equals("type")) {
            if (tokens.size() < 2) return;
            String target = tokens.get(1);
            if (BUILTINS.contains(target)) {
                out.println(target + " is a shell builtin");
            } else {
                String path = getPath(target);
                if (path != null) {
                    out.println(target + " is " + path);
                } else {
                    out.println(target + ": not found");
                }
            }
        }
    }

    private static String getPath(String command) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(":")) {
            File file = new File(dir, command);
            if (file.exists() && file.isFile() && file.canExecute()) return file.getAbsolutePath();
        }
        return null;
    }
    
    private static void reapJobs(PrintStream out, boolean show) {}
}