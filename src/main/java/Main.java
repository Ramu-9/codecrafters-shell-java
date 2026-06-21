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

    static class Job {
        int id;
        Process process;
        String command;   // stored exactly as typed (with & if background)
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
                    historyIndex = -1;

                    if (!inputLine.trim().isEmpty()) {
                        historyList.add(inputLine.trim());
                    }

                    processAndExecute(inputLine);
                    reapJobs(System.out, true);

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

    // Returns the most recently added job (current job)
    private static Job getCurrentJob() {
        if (activeJobs.isEmpty()) return null;
        return activeJobs.get(activeJobs.size() - 1);
    }

    // Returns the second-most-recently added job (previous job)
    private static Job getPreviousJob() {
        if (activeJobs.size() < 2) return null;
        return activeJobs.get(activeJobs.size() - 2);
    }

    // Bash-style job marker: current job gets '+', previous job gets '-',
    // any older job gets a blank space (to preserve column alignment).
    private static String markerFor(Job job, Job currentJob, Job previousJob) {
        if (job == currentJob) return "+";
        if (job == previousJob) return "-";
        return " ";
    }

    private static void reapJobs(PrintStream out, boolean show) {
        Job currentJob = getCurrentJob(); // snapshot before removal
        Job previousJob = getPreviousJob();
        Iterator<Job> iterator = activeJobs.iterator();
        while (iterator.hasNext()) {
            Job job = iterator.next();
            if (!job.process.isAlive()) {
                if (show) {
                    String cmdForDisplay = job.command;
                    if (cmdForDisplay.endsWith(" &")) {
                        cmdForDisplay = cmdForDisplay.substring(0, cmdForDisplay.length() - 2);
                    }
                    String marker = markerFor(job, currentJob, previousJob);
                    out.println(String.format("[%d]%s  %s                 %s",
                            job.id, marker, "Done", cmdForDisplay));
                }
                iterator.remove();
            }
        }
    }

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
        String originalInput = inputLine.trim();
        if (originalInput.isEmpty()) return;

        boolean background = false;
        String execCommand = originalInput;
        if (originalInput.endsWith("&")) {
            background = true;
            execCommand = originalInput.substring(0, originalInput.length() - 1).trim();
            if (execCommand.isEmpty()) {
                System.out.println("syntax error: unexpected token `&'");
                return;
            }
        }

        // ---------- Pipeline handling ----------
        if (execCommand.contains("|")) {
            try {
                String[] pipeSegments = execCommand.split("\\|");
                List<ProcessBuilder> pbs = new ArrayList<>();
                for (String segment : pipeSegments) {
                    String trimmed = segment.trim();
                    if (trimmed.isEmpty()) {
                        System.out.println("syntax error: unexpected token `|'");
                        return;
                    }
                    ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c", trimmed);
                    pb.directory(new File(currentWorkingDirectory));
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    pbs.add(pb);
                }
                pbs.get(pbs.size() - 1).redirectOutput(ProcessBuilder.Redirect.INHERIT);
                List<Process> processes = ProcessBuilder.startPipeline(pbs);
                if (background) {
                    int jobId = getNextJobId();
                    Process firstProcess = processes.get(0);
                    System.out.println("[" + jobId + "] " + firstProcess.pid());
                    activeJobs.add(new Job(jobId, firstProcess, originalInput, "Running"));
                } else {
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

        // Normal command
        List<String> tokens = new ArrayList<>(Arrays.asList(execCommand.split("\\s+")));
        String command = tokens.get(0);

        if (BUILTINS.contains(command)) {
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
                        activeJobs.add(new Job(jobId, process, originalInput, "Running"));
                    } else {
                        pb.start().waitFor();
                        reapJobs(System.out, true);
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
            System.exit(0);
        } else if (command.equals("complete")) {
            if (tokens.size() < 2) {
                err.println("complete: usage: complete [-pr] [-F function] [name ...]");
                return;
            }
            if (tokens.get(1).equals("-p")) {
                if (tokens.size() < 3) {
                    for (Map.Entry<String, String> entry : completionSpecs.entrySet()) {
                        out.println("complete " + entry.getValue() + " " + entry.getKey());
                    }
                } else {
                    for (int i = 2; i < tokens.size(); i++) {
                        String target = tokens.get(i);
                        String spec = completionSpecs.get(target);
                        if (spec != null) {
                            out.println("complete " + spec + " " + target);
                        } else {
                            err.println("complete: " + target + ": no completion specification");
                        }
                    }
                }
            } else if (tokens.get(1).equals("-r")) {
                if (tokens.size() < 3) {
                    completionSpecs.clear();
                } else {
                    for (int i = 2; i < tokens.size(); i++) {
                        String target = tokens.get(i);
                        if (completionSpecs.containsKey(target)) {
                            completionSpecs.remove(target);
                        } else {
                            err.println("complete: " + target + ": no completion specification");
                        }
                    }
                }
            } else {
                // Registration form: complete [options...] name
                String target = tokens.get(tokens.size() - 1);
                String spec = String.join(" ", tokens.subList(1, tokens.size() - 1));
                completionSpecs.put(target, spec);
            }
        } else if (command.equals("jobs")) {
            // Reflect each job's *current* live status; any job that has
            // actually finished is reported here as Done AND removed right
            // away, so the automatic reapJobs() call right after this
            // command doesn't print a duplicate notification for it.
            Job currentJob = getCurrentJob();
            Job previousJob = getPreviousJob();
            List<Job> finishedJobs = new ArrayList<>();
            for (Job job : activeJobs) {
                String marker = markerFor(job, currentJob, previousJob);
                String status;
                String cmdForDisplay = job.command;
                if (job.process.isAlive()) {
                    status = "Running";
                } else {
                    status = "Done";
                    if (cmdForDisplay.endsWith(" &")) {
                        cmdForDisplay = cmdForDisplay.substring(0, cmdForDisplay.length() - 2);
                    }
                    finishedJobs.add(job);
                }
                out.println(String.format("[%d]%s  %s                 %s",
                        job.id, marker, status, cmdForDisplay));
            }
            activeJobs.removeAll(finishedJobs);
        } else if (command.equals("fg")) {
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