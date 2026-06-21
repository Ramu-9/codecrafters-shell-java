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

                // Handle Up Arrow (Escape Sequence)
                if (code == 27) {
                    int next1 = System.in.read();
                    int next2 = System.in.read();
                    if (next1 == '[' && next2 == 'A' && !historyList.isEmpty()) {
                        historyIndex = (historyIndex == -1) ? historyList.size() - 1 : Math.max(0, historyIndex - 1);
                        int len = inputBuilder.length();
                        for (int i = 0; i < len; i++) System.out.print("\b \b");
                        inputBuilder.setLength(0);
                        inputBuilder.append(historyList.get(historyIndex));
                        System.out.print(inputBuilder.toString());
                        System.out.flush();
                    }
                    continue;
                }

                if (code == '\r' || code == '\n') {
                    System.out.print("\n");
                    System.out.flush();
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    historyIndex = -1;
                    
                    if (!inputLine.trim().isEmpty()) historyList.add(inputLine.trim());
                    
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
        List<String> tokens = new ArrayList<>(Arrays.asList(input.split("\\s+")));
        String command = tokens.get(0);

        // Simple external command execution logic
        String commandPath = getPath(command);
        if (BUILTINS.contains(command)) {
            executeBuiltin(tokens, System.out, System.err);
        } else if (commandPath != null) {
            try {
                ProcessBuilder pb = new ProcessBuilder(tokens);
                pb.inheritIO();
                pb.start().waitFor();
            } catch (Exception e) {
                System.out.println(command + ": command not found");
            }
        } else {
            // FIX: Ensure this is printed for ALL invalid commands
            System.out.println(command + ": command not found");
        }
    }

    private static void executeBuiltin(List<String> tokens, PrintStream out, PrintStream err) {
        String cmd = tokens.get(0);
        if (cmd.equals("echo")) out.println(String.join(" ", tokens.subList(1, tokens.size())));
        else if (cmd.equals("pwd")) out.println(currentWorkingDirectory);
        else if (cmd.equals("history")) {
            for (int i = 0; i < historyList.size(); i++) out.println("  " + (i + 1) + " " + historyList.get(i));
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
    
    private static void reapJobs(PrintStream out, boolean show) {} // Keep your existing job logic
}