import java.io.File;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

                if (code == 27) {
                    int n1 = System.in.read();
                    int n2 = System.in.read();
                    if (n1 == '[' && n2 == 'A') {
                        historyIndex = (historyIndex == -1) ? historyList.size() - 1 : Math.max(0, historyIndex - 1);
                        refreshInput(inputBuilder, historyList.get(historyIndex));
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

    private static void refreshInput(StringBuilder b, String s) {
        for (int i = 0; i < b.length(); i++) System.out.print("\b \b");
        b.setLength(0);
        b.append(s);
        System.out.print(s);
        System.out.flush();
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        boolean background = input.endsWith("&");
        String execCommand = background ? input.substring(0, input.length() - 1).trim() : input;

        List<List<String>> stages = new ArrayList<>();
        for (String segment : execCommand.split("\\|")) {
            stages.add(Arrays.asList(segment.trim().split("\\s+")));
        }

        for (int i = 0; i < stages.size(); i++) {
            List<String> tokens = stages.get(i);
            String cmd = tokens.get(0);
            boolean isLast = (i == stages.size() - 1);

            if (BUILTINS.contains(cmd)) {
                executeBuiltin(tokens, System.out, System.err);
            } else {
                String path = getPath(cmd);
                if (path != null) {
                    try {
                        ProcessBuilder pb = new ProcessBuilder(tokens);
                        pb.inheritIO();
                        Process p = pb.start();
                        if (isLast && !background) p.waitFor();
                        else if (isLast && background) {
                            System.out.println("[" + getNextJobId() + "] " + p.pid());
                            activeJobs.add(new Job(getNextJobId(), p, execCommand, "Running"));
                        }
                    } catch (Exception e) { System.out.println(cmd + ": command not found"); }
                } else {
                    System.out.println(cmd + ": command not found");
                }
            }
        }
    }

    private static void executeBuiltin(List<String> tokens, PrintStream out, PrintStream err) {
        String cmd = tokens.get(0);
        if (cmd.equals("echo")) {
            out.println(String.join(" ", tokens.subList(1, tokens.size())));
        } else if (cmd.equals("pwd")) {
            out.println(currentWorkingDirectory);
        } else if (cmd.equals("history")) {
            int limit = tokens.size() > 1 ? Integer.parseInt(tokens.get(1)) : historyList.size();
            int start = Math.max(0, historyList.size() - limit);
            for (int i = start; i < historyList.size(); i++) {
                out.println(String.format("%5d %s", (i + 1), historyList.get(i)));
            }
        } else if (cmd.equals("cd")) {
            String path = tokens.size() > 1 ? tokens.get(1) : System.getenv("HOME");
            File dir = new File(path.equals("~") ? System.getenv("HOME") : path);
            if (!dir.isAbsolute()) dir = new File(currentWorkingDirectory, path);
            if (dir.exists() && dir.isDirectory()) {
                try { currentWorkingDirectory = dir.getCanonicalPath(); } catch (Exception ignored) {}
            } else {
                err.println("cd: " + path + ": No such file or directory");
            }
        } else if (cmd.equals("type")) {
            if (tokens.size() > 1) {
                String target = tokens.get(1);
                if (BUILTINS.contains(target)) out.println(target + " is a shell builtin");
                else {
                    String path = getPath(target);
                    if (path != null) out.println(target + " is " + path);
                    else out.println(target + ": not found");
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

    private static int getNextJobId() { return activeJobs.size() + 1; }
    private static void reapJobs(PrintStream out, boolean show) {}
}