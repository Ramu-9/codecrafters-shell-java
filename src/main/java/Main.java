import java.io.File;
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

                if (code == '\r' || code == '\n') {
                    System.out.print("\n");
                    System.out.flush();
                    
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    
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

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;
        
        // Split input into tokens correctly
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
                // FIXED: Use String.format("%5d", ...) to ensure leading spaces match expected output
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