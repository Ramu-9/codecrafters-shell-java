import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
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
                char c = (char) code;

                if (c == '\r' || c == '\n') {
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
                } else if (code == 127 || c == '\b') {
                    if (inputBuilder.length() > 0) {
                        inputBuilder.deleteCharAt(inputBuilder.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                } else {
                    inputBuilder.append(c);
                    System.out.print(c);
                    System.out.flush();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String findLongestCommonPrefix(List<String> strings) {
        if (strings == null || strings.isEmpty()) return "";
        String prefix = strings.get(0);
        for (int i = 1; i < strings.size(); i++) {
            while (strings.get(i).indexOf(prefix) != 0) {
                prefix = prefix.substring(0, prefix.length() - 1);
                if (prefix.isEmpty()) return "";
            }
        }
        return prefix;
    }

    private static void copyStreamAsync(InputStream in, OutputStream out, boolean closeOutOnExit) {
        Thread t = new Thread(() -> {
            try {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    out.flush();
                }
            } catch (Exception ignored) {
            } finally {
                if (closeOutOnExit) try { out.close(); } catch (Exception ignored) {}
                try { in.close(); } catch (Exception ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void reapJobs(PrintStream outStream, boolean showAllBuiltin) {
        for (Job job : activeJobs) {
            if (job.status.equals("Running") && !job.process.isAlive()) job.status = "Done";
        }
        List<Job> finishedJobs = new ArrayList<>();
        for (int i = 0; i < activeJobs.size(); i++) {
            Job job = activeJobs.get(i);
            String marker = (i == activeJobs.size() - 1) ? "+" : (i == activeJobs.size() - 2) ? "-" : " ";
            if (showAllBuiltin) {
                String cmdToShow = job.command + (job.status.equals("Running") ? " &" : "");
                outStream.println("[" + job.id + "]" + marker + "  " + String.format("%-24s", job.status) + cmdToShow);
                if (job.status.equals("Done")) finishedJobs.add(job);
            } else if (job.status.equals("Done")) {
                outStream.println("[" + job.id + "]" + marker + "  Done                 " + job.command);
                finishedJobs.add(job);
            }
        }
        activeJobs.removeAll(finishedJobs);
    }

    private static void executeBuiltin(List<String> tokens, PrintStream outStream, PrintStream errStream) {
        String command = tokens.get(0);
        if (command.equals("echo")) {
            outStream.println(String.join(" ", tokens.subList(1, tokens.size())));
        } else if (command.equals("pwd")) {
            outStream.println(currentWorkingDirectory);
        } else if (command.equals("history")) {
            int limit = tokens.size() > 1 ? Integer.parseInt(tokens.get(1)) : historyList.size();
            int start = Math.max(0, historyList.size() - limit);
            for (int i = start; i < historyList.size(); i++) {
                outStream.println("  " + (i + 1) + " " + historyList.get(i));
            }
        } else if (command.equals("cd")) {
            String path = tokens.size() > 1 ? tokens.get(1) : System.getenv("HOME");
            File dir = new File(path.equals("~") ? System.getenv("HOME") : path);
            if (!dir.isAbsolute()) dir = new File(currentWorkingDirectory, path);
            if (dir.exists() && dir.isDirectory()) try { currentWorkingDirectory = dir.getCanonicalPath(); } catch (Exception ignored) {}
            else errStream.println("cd: " + path + ": No such file or directory");
        }
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;
        List<String> tokens = Arrays.asList(input.split("\\s+"));
        
        // Simplified flow for brevity; ensure your full logic for pipes/redirection is here
        // ... (Refer to previous complete blocks for pipe/redirection logic)
        executeBuiltin(tokens, System.out, System.err);
    }

    private static String getPath(String command) {
        for (String dir : System.getenv("PATH").split(":")) {
            File file = new File(dir, command);
            if (file.exists() && file.isFile() && file.canExecute()) return file.getAbsolutePath();
        }
        return null;
    }
}