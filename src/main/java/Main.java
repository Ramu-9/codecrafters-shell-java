import java.io.File;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList(
            "exit", "echo", "type", "pwd", "cd", "complete", "jobs", "fg", "history"
    );

    private static final Map<String, String> completionSpecs = new HashMap<>();
    private static final List<Job> activeJobs = new ArrayList<>();
    private static final List<String> historyList = new ArrayList<>();
    private static int historyIndex = -1;
    private static int nextJobId = 1; // for recycling, we'll compute dynamically later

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
            new ProcessBuilder("/bin/sh", "-c", "stty -icanon -echo < /dev/tty")
                    .start().waitFor();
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
        } catch (Exception e) {
            e.printStackTrace();
        }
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

    // Reaps finished background jobs and removes them from activeJobs,
    // optionally printing a message.  Also recalculates nextJobId if needed.
    private static void reapJobs(PrintStream out, boolean show) {
        Iterator<Job> iterator = activeJobs.iterator();
        while (iterator.hasNext()) {
            Job job = iterator.next();
            if (!job.process.isAlive()) {
                if (show) {
                    out.println("[" + job.id + "]+ Done               " + job.command);
                }
                iterator.remove();
            }
        }
    }

    // Returns the smallest positive integer not currently used by an active job.
    private static int getNextJobId() {
        Set<Integer> usedIds = new HashSet<>();
        for (Job job : activeJobs) {
            usedIds.add(job.id);
        }
        int id = 1;
        while (usedIds.contains(id)) {
            id++;
        }
        return id;
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        // Check for background execution
        boolean background = false;
        if (input.endsWith("&")) {
            background = true;
            input = input.substring(0, input.length() - 1).trim();
            if (input.isEmpty()) {
                System.out.println("syntax error: unexpected token `&'");
                return;
            }
        }

        // ---------- Pipeline handling ----------
        if (input.contains("|")) {
            try {
                String[] pipeSegments = input.split("\\|");

                List<ProcessBuilder> pbs = new ArrayList<>();

                for (String segment : pipeSegments) {
                    String trimmed = segment.trim();

                    if (trimmed.isEmpty()) {
                        System.out.println("syntax error: unexpected token `|'");
                        return;
                    }

                    ProcessBuilder pb =
                            new ProcessBuilder("/bin/sh", "-c", trimmed);

                    pb.directory(new File(currentWorkingDirectory));
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    pbs.add(pb);
                }

                // Only the last process's output goes to the terminal (even in background)
                pbs.get(pbs.size() - 1)
                        .redirectOutput(ProcessBuilder.Redirect.INHERIT);

                List<Process> processes = ProcessBuilder.startPipeline(pbs);

                if (background) {
                    int jobId = getNextJobId();
                    Process firstProcess = processes.get(0);
                    System.out.println("[" + jobId + "] " + firstProcess.pid());
                    activeJobs.add(new Job(jobId, firstProcess, inputLine, "Running"));
                    // Do not wait for processes; they run in background
                } else {
                    // Foreground: wait for all to finish
                    for (Process p : processes) {
                        p.waitFor();
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            return;
        }
        // -------------------------------------------

        // Normal (non-pipe) command execution
        List<String> tokens = new ArrayList<>(Arrays.asList(input.split("\\s+")));
        String command = tokens.get(0);

        if (BUILTINS.contains(command)) {
            // Builtins are executed in foreground only
            if (background) {
                System.out.println("cannot run builtin command in background: " + command);
            } else {
                executeBuiltin(tokens, System.out, System.err);
            }
        } else {
            String commandPath = getPath(command);
            if (commandPath != null) {
                try {
                    ProcessBuilder pb = new ProcessBuilder(tokens);
                    pb.directory(new File(currentWorkingDirectory));
                    pb.inheritIO();
                    if (background) {
                        Process process = pb.start();
                        int jobId = getNextJobId();
                        System.out.println("[" + jobId + "] " + process.pid());
                        activeJobs.add(new Job(jobId, process, inputLine, "Running"));
                    } else {
                        pb.start().waitFor();
                    }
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
                try {
                    currentWorkingDirectory = dir.getCanonicalPath();
                } catch (Exception ignored) {}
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
        } else if (command.equals("exit")) {
            // The exit builtin is not handled in previous stages, but may appear
            System.exit(0);
        } else if (command.equals("jobs")) {
            for (Job job : activeJobs) {
                out.println("[" + job.id + "] " + job.status + "   " + job.command);
            }
        } else if (command.equals("fg")) {
            // fg implementation: bring a background job to foreground
            if (tokens.size() < 2) {
                err.println("fg: usage: fg %<jobid>");
                return;
            }
            String arg = tokens.get(1);
            if (!arg.startsWith("%")) {
                err.println("fg: expected %<jobid>");
                return;
            }
            int id;
            try {
                id = Integer.parseInt(arg.substring(1));
            } catch (NumberFormatException e) {
                err.println("fg: invalid job id");
                return;
            }
            Job targetJob = null;
            for (Job job : activeJobs) {
                if (job.id == id) {
                    targetJob = job;
                    break;
                }
            }
            if (targetJob == null) {
                err.println("fg: %" + id + ": no such job");
                return;
            }
            try {
                targetJob.process.waitFor();
                activeJobs.remove(targetJob);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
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
}