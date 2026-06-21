import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd", "complete", "jobs", "fg");
    
    // Static map to store registered completion specifications (command -> completerPath)
    private static final Map<String, String> completionSpecs = new HashMap<>();

    // Static structures to keep track of background jobs
    private static final List<Job> activeJobs = new ArrayList<>();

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
        // Force the terminal driver into non-canonical, non-echoing (raw) mode 
        try {
            new ProcessBuilder("/bin/sh", "-c", "stty -icanon -echo < /dev/tty").start().waitFor();
        } catch (Exception ignored) {}

        System.out.print("$ ");
        System.out.flush();

        StringBuilder inputBuilder = new StringBuilder();
        int tabCount = 0;   
        boolean seenCr = false; 

        try {
            while (true) {
                int code = System.in.read();
                if (code == -1) break;
                char c = (char) code;

                if (c == '\r') {
                    seenCr = true;
                    tabCount = 0;
                    System.out.print("\n");
                    System.out.flush();
                    
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    
                    processAndExecute(inputLine);
                    reapJobs(System.out, false);
                    
                    System.out.print("$ ");
                    System.out.flush();
                } else if (c == '\n') {
                    if (seenCr) {
                        seenCr = false; 
                    } else {
                        tabCount = 0;
                        System.out.print("\n");
                        System.out.flush();
                        
                        String inputLine = inputBuilder.toString();
                        inputBuilder.setLength(0);
                        
                        processAndExecute(inputLine);
                        reapJobs(System.out, false);
                        
                        System.out.print("$ ");
                        System.out.flush();
                    }
                } else if (c == '\t') {
                    seenCr = false;
                    String currentInput = inputBuilder.toString();
                    
                    String firstWord = "";
                    if (!currentInput.trim().isEmpty()) {
                        firstWord = currentInput.trim().split("\\s+")[0];
                    }

                    // ==========================================================
                    // PROGRAMMABLE COMPLETION INTERCEPTION
                    // ==========================================================
                    if (!firstWord.isEmpty() && completionSpecs.containsKey(firstWord)) {
                        boolean inputAdvanced = false;
                        try {
                            String completerScript = completionSpecs.get(firstWord);
                            
                            String inputForArgs = currentInput.stripLeading();
                            boolean endsWithSpace = inputForArgs.endsWith(" ") || inputForArgs.endsWith("\t");
                            String[] typedWords = inputForArgs.trim().split("\\s+");
                            
                            String argv1 = firstWord;
                            String argv2 = "";
                            String argv3 = "";
                            
                            if (typedWords.length > 0 && !typedWords[0].isEmpty()) {
                                if (endsWithSpace) {
                                    argv2 = "";
                                    argv3 = typedWords[typedWords.length - 1];
                                } else {
                                    argv2 = typedWords[typedWords.length - 1];
                                    if (typedWords.length >= 2) {
                                        argv3 = typedWords[typedWords.length - 2];
                                    }
                                }
                            }

                            ProcessBuilder pbCompleter = new ProcessBuilder(completerScript, argv1, argv2, argv3);
                            Map<String, String> env = pbCompleter.environment();
                            env.put("COMP_LINE", currentInput);
                            env.put("COMP_POINT", String.valueOf(currentInput.length()));
                            
                            Process pCompleter = pbCompleter.start();
                            
                            BufferedReader reader = new BufferedReader(new InputStreamReader(pCompleter.getInputStream()));
                            List<String> scriptMatches = new ArrayList<>();
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (!line.trim().isEmpty()) {
                                    scriptMatches.add(line.trim());
                                }
                            }
                            pCompleter.waitFor();
                            
                            Collections.sort(scriptMatches);
                            
                            if (scriptMatches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (scriptMatches.size() == 1) {
                                String completedWord = scriptMatches.get(0);
                                int toDelete = argv2.length();
                                if (toDelete > 0) {
                                    inputBuilder.setLength(inputBuilder.length() - toDelete);
                                    for (int i = 0; i < toDelete; i++) {
                                        System.out.print("\b \b");
                                    }
                                }
                                String completion = completedWord + " ";
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(scriptMatches);
                                if (lcp.length() > argv2.length()) {
                                    String completion = lcp.substring(argv2.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0;
                                    inputAdvanced = true;
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < scriptMatches.size(); i++) {
                                            System.out.print(scriptMatches.get(i));
                                            if (i < scriptMatches.size() - 1) {
                                                System.out.print("  ");
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        } catch (Exception e) {
                            System.out.print("\u0007");
                            System.out.flush();
                            tabCount = 0;
                        }
                        if (!inputAdvanced && tabCount == 0) {
                            tabCount = 0;
                        }
                    } else {
                        // ==========================================================
                        // FALLBACK TO STANDARD COMPLETION LOGIC
                        // ==========================================================
                        int lastSpace = currentInput.lastIndexOf(' ');
                        
                        if (lastSpace == -1) {
                            List<String> matches = new ArrayList<>();
                            for (String builtin : BUILTINS) {
                                if (builtin.startsWith(currentInput)) {
                                    matches.add(builtin);
                                }
                            }
                            
                            String pathEnv = System.getenv("PATH");
                            if (pathEnv != null && !pathEnv.isEmpty()) {
                                String[] directories = pathEnv.split(":");
                                for (String dirPath : directories) {
                                    File dir = new File(dirPath);
                                    if (dir.exists() && dir.isDirectory()) {
                                        File[] files = dir.listFiles();
                                        if (files != null) {
                                            for (File file : files) {
                                                if (file.isFile() && file.canExecute()) {
                                                    String name = file.getName();
                                                    if (name.startsWith(currentInput) && !matches.contains(name)) {
                                                        matches.add(name);
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            
                            Collections.sort(matches);
                            
                            if (matches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (matches.size() == 1) {
                                String completion = matches.get(0).substring(currentInput.length()) + " ";
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(matches);
                                if (lcp.length() > currentInput.length()) {
                                    String completion = lcp.substring(currentInput.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0;
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < matches.size(); i++) {
                                            System.out.print(matches.get(i));
                                            if (i < matches.size() - 1) {
                                                System.out.print("  ");
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        } else {
                            String fullToken = currentInput.substring(lastSpace + 1);
                            List<String> matches = new ArrayList<>();
                            String filePrefix = "";
                            File targetDir = null;

                            if (fullToken.contains("/")) {
                                int lastSlash = fullToken.lastIndexOf('/');
                                String dirPart = fullToken.substring(0, lastSlash + 1);
                                filePrefix = fullToken.substring(lastSlash + 1);
                                
                                targetDir = new File(dirPart);
                                if (!targetDir.isAbsolute()) {
                                    targetDir = new File(currentWorkingDirectory, dirPart);
                                }
                            } else {
                                filePrefix = fullToken;
                                targetDir = new File(currentWorkingDirectory);
                            }
                            
                            if (targetDir.exists() && targetDir.isDirectory()) {
                                File[] files = targetDir.listFiles();
                                if (files != null) {
                                    for (File file : files) {
                                        if (file.getName().startsWith(filePrefix)) {
                                            matches.add(file.getName());
                                        }
                                    }
                                }
                            }
                            
                            Collections.sort(matches);
                            
                            if (matches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (matches.size() == 1) {
                                String matchedName = matches.get(0);
                                File matchedFile = new File(targetDir, matchedName);
                                String completion = matchedName.substring(filePrefix.length());
                                
                                if (matchedFile.isDirectory()) {
                                    completion += "/";
                                } else {
                                    completion += " ";
                                }
                                
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(matches);
                                if (lcp.length() > filePrefix.length()) {
                                    String completion = lcp.substring(filePrefix.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0; 
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < matches.size(); i++) {
                                            String matchedName = matches.get(i);
                                            File matchedFile = new File(targetDir, matchedName);
                                            
                                            System.out.print(matchedName);
                                            if (matchedFile.isDirectory()) {
                                                System.out.print("/");
                                            }
                                            
                                            if (i < matches.size() - 1) {
                                                System.out.print("  "); 
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        }
                    }
                } else if (code == 127 || c == '\b') {
                    seenCr = false;
                    tabCount = 0; 
                    if (inputBuilder.length() > 0) {
                        inputBuilder.deleteCharAt(inputBuilder.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                } else {
                    seenCr = false;
                    tabCount = 0; 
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
        if (strings == null || strings.isEmpty()) {
            return "";
        }
        String prefix = strings.get(0);
        for (int i = 1; i < strings.size(); i++) {
            while (strings.get(i).indexOf(prefix) != 0) {
                prefix = prefix.substring(0, prefix.length() - 1);
                if (prefix.isEmpty()) {
                    return "";
                }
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
                if (closeOutOnExit) {
                    try { out.close(); } catch (Exception ignored) {}
                }
                try { in.close(); } catch (Exception ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void reapJobs(PrintStream outStream, boolean showAllBuiltin) {
        for (Job job : activeJobs) {
            if (job.status.equals("Running") && !job.process.isAlive()) {
                job.status = "Done";
            }
        }

        List<Job> finishedJobs = new ArrayList<>();
        for (int i = 0; i < activeJobs.size(); i++) {
            Job job = activeJobs.get(i);

            String marker = " ";
            if (i == activeJobs.size() - 1) {
                marker = "+";
            } else if (i == activeJobs.size() - 2) {
                marker = "-";
            }

            if (showAllBuiltin) {
                String cmdToShow = job.command;
                if (job.status.equals("Running")) {
                    cmdToShow += " &";
                }
                outStream.println("[" + job.id + "]" + marker + "  " + job.status + "                 " + cmdToShow);
                if (job.status.equals("Done")) {
                    finishedJobs.add(job);
                }
            } else {
                if (job.status.equals("Done")) {
                    outStream.println("[" + job.id + "]" + marker + "  " + job.status + "                 " + job.command);
                    finishedJobs.add(job);
                }
            }
        }
        activeJobs.removeAll(finishedJobs);
    }

    private static void executeBuiltin(List<String> tokens, PrintStream outStream, PrintStream errStream) {
        String command = tokens.get(0);
        if (command.equals("echo")) {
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
        } else if (command.equals("complete")) {
            if (tokens.size() > 2 && tokens.get(1).equals("-p")) {
                String targetCmd = tokens.get(2);
                if (completionSpecs.containsKey(targetCmd)) {
                    outStream.println("complete -C '" + completionSpecs.get(targetCmd) + "' " + targetCmd);
                } else {
                    outStream.println("complete: " + targetCmd + ": no completion specification");
                }
            } else if (tokens.size() > 2 && tokens.get(1).equals("-r")) {
                String targetCmd = tokens.get(2);
                completionSpecs.remove(targetCmd);
            } else if (tokens.size() > 3 && tokens.get(1).equals("-C")) {
                String path = tokens.get(2);
                String targetCmd = tokens.get(3);
                completionSpecs.put(targetCmd, path);
            }
        } else if (command.equals("jobs")) {
            reapJobs(outStream, true);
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
        }
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        List<String> tokens = parseArguments(input);
        if (tokens.isEmpty()) return;

        // Detect and Extract Background Execution Token (&)
        boolean isBackground = false;
        if (tokens.get(tokens.size() - 1).equals("&")) {
            isBackground = true;
            tokens.remove(tokens.size() - 1);
        }
        if (tokens.isEmpty()) return;

        // Detect and Extract Redirection & Append Operators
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

        // Group tokens into structural pipeline segments cleanly split on "|"
        List<List<String>> stages = new ArrayList<>();
        List<String> currentStage = new ArrayList<>();
        for (String token : tokens) {
            if (token.equals("|")) {
                stages.add(currentStage);
                currentStage = new ArrayList<>();
            } else {
                currentStage.add(token);
            }
        }
        stages.add(currentStage);

        // Routing references for standard outputs
        PrintStream outStream = System.out;
        PrintStream errStream = System.err;
        FileOutputStream fosOut = null;
        FileOutputStream fosErr = null;
        
        if (isRedirect && BUILTINS.contains(stages.get(stages.size() - 1).get(0))) {
            try {
                File outFile = new File(redirectFile);
                if (!outFile.isAbsolute()) outFile = new File(currentWorkingDirectory, redirectFile);
                if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
                fosOut = new FileOutputStream(outFile, isAppend);
                outStream = new PrintStream(fosOut);
            } catch (Exception ignored) {}
        }

        if (isRedirectStderr && BUILTINS.contains(stages.get(stages.size() - 1).get(0))) {
            try {
                File errFile = new File(redirectStderrFile);
                if (!errFile.isAbsolute()) errFile = new File(currentWorkingDirectory, redirectStderrFile);
                if (errFile.getParentFile() != null) errFile.getParentFile().mkdirs();
                fosErr = new FileOutputStream(errFile, isAppendStderr);
                errStream = new PrintStream(fosErr);
            } catch (Exception ignored) {}
        }

        // Handle single command fast paths for state-mutating builtins (cd, exit)
        if (stages.size() == 1) {
            List<String> stageTokens = stages.get(0);
            String stageCmd = stageTokens.get(0);
            if (stageCmd.equals("exit")) {
                System.exit(0);
            }
            if (BUILTINS.contains(stageCmd)) {
                executeBuiltin(stageTokens, outStream, errStream);
                if (fosOut != null) outStream.close();
                if (fosErr != null) errStream.close();
                return;
            }
        }

        // ==========================================================
        // ASYNCHRONOUS PIPELINE EXECUTION LOOPS
        // ==========================================================
        InputStream currentIn = null; 

        for (int i = 0; i < stages.size(); i++) {
            List<String> stageTokens = stages.get(i);
            if (stageTokens.isEmpty()) continue;
            
            String stageCmd = stageTokens.get(0);
            boolean isLast = (i == stages.size() - 1);
            
            PipedOutputStream pipeOut = null;
            InputStream nextIn = null;
            if (!isLast) {
                pipeOut = new PipedOutputStream();
                try {
                    nextIn = new PipedInputStream(pipeOut);
                } catch (Exception ignored) {}
            }
            
            InputStream targetIn = currentIn;
            OutputStream targetOut = isLast ? outStream : pipeOut;
            PrintStream targetPrintOut = new PrintStream(targetOut);
            PrintStream targetPrintErr = isLast ? errStream : System.err;
            
            if (BUILTINS.contains(stageCmd)) {
                final PipedOutputStream finalPipeOut = pipeOut;
                Thread builtinThread = new Thread(() -> {
                    executeBuiltin(stageTokens, targetPrintOut, targetPrintErr);
                    targetPrintOut.flush();
                    if (finalPipeOut != null) {
                        try { finalPipeOut.close(); } catch (Exception ignored) {}
                    }
                });
                builtinThread.start();
                if (isLast) {
                    try { builtinThread.join(); } catch (Exception ignored) {}
                }
            } else {
                String commandPath = stageCmd.contains("/") ? stageCmd : getPath(stageCmd);
                if (commandPath != null) {
                    try {
                        List<String> bashCmd = new ArrayList<>();
                        bashCmd.add("bash");
                        bashCmd.add("-c");
                        bashCmd.add("exec -a \"$1\" \"$2\" \"${@:3}\"");
                        bashCmd.add("bash");
                        bashCmd.add(stageCmd);
                        bashCmd.add(commandPath);
                        for (int j = 1; j < stageTokens.size(); j++) {
                            bashCmd.add(stageTokens.get(j));
                        }
                        
                        ProcessBuilder pb = new ProcessBuilder(bashCmd);
                        pb.directory(new File(currentWorkingDirectory));
                        
                        if (targetIn == null) {
                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        } else {
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (isLast) {
                            if (isRedirect) {
                                File outFile = new File(redirectFile);
                                if (!outFile.isAbsolute()) outFile = new File(currentWorkingDirectory, redirectFile);
                                if (isAppend) {
                                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                                } else {
                                    pb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                                }
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (isLast && isRedirectStderr) {
                            File errFile = new File(redirectStderrFile);
                            if (!errFile.isAbsolute()) errFile = new File(currentWorkingDirectory, redirectStderrFile);
                            if (isAppendStderr) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.to(errFile));
                            }
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                        
                        Process process = pb.start();
                        
                        if (targetIn != null) {
                            copyStreamAsync(targetIn, process.getOutputStream(), true);
                        }
                        if (!isLast) {
                            copyStreamAsync(process.getInputStream(), targetOut, true);
                        }
                        
                        if (isLast) {
                            if (isBackground) {
                                int jobId = 1;
                                if (!activeJobs.isEmpty()) {
                                    int maxId = 0;
                                    for (Job j : activeJobs) {
                                        if (j.id > maxId) maxId = j.id;
                                    }
                                    jobId = maxId + 1;
                                }

                                String cleanJobCmd = inputLine.trim();
                                int lastAmp = cleanJobCmd.lastIndexOf('&');
                                if (lastAmp != -1) {
                                    cleanJobCmd = cleanJobCmd.substring(0, lastAmp).trim();
                                }

                                Job job = new Job(jobId, process, cleanJobCmd, "Running");
                                activeJobs.add(job);
                                
                                System.out.println("[" + job.id + "] " + process.pid());
                                System.out.flush();
                            } else {
                                process.waitFor();
                            }
                        }
                    } catch (Exception e) {
                        System.out.println(stageCmd + ": command not found");
                    }
                } else {
                    System.out.println(stageCmd + ": command not found");
                }
            }
            currentIn = nextIn;
        }

        if (command.equals("fg") && !tokens.isEmpty()) {
            Job targetJob = null;
            if (tokens.size() > 1) {
                String arg = tokens.get(1);
                int targetId = -1;
                try {
                    if (arg.startsWith("%")) targetId = Integer.parseInt(arg.substring(1));
                    else targetId = Integer.parseInt(arg);
                    for (Job job : activeJobs) {
                        if (job.id == targetId) {
                            targetJob = job;
                            break;
                        }
                    }
                } catch (NumberFormatException ignored) {}
            } else {
                if (!activeJobs.isEmpty()) targetJob = activeJobs.get(activeJobs.size() - 1);
            }

            if (targetJob != null) {
                outStream.println(targetJob.command);
                try { targetJob.process.waitFor(); } catch (Exception ignored) {}
                activeJobs.remove(targetJob);
            } else {
                errStream.println("fg: no such job");
            }
        }

        if (fosOut != null) try { fosOut.close(); } catch (Exception ignored) {}
        if (fosErr != null) try { fosErr.close(); } catch (Exception ignored) {}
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
}import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Main {
    private static String currentWorkingDirectory = System.getProperty("user.dir");
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd", "complete", "jobs", "fg");
    
    // Static map to store registered completion specifications (command -> completerPath)
    private static final Map<String, String> completionSpecs = new HashMap<>();

    // Static structures to keep track of background jobs
    private static final List<Job> activeJobs = new ArrayList<>();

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
        // Force the terminal driver into non-canonical, non-echoing (raw) mode 
        try {
            new ProcessBuilder("/bin/sh", "-c", "stty -icanon -echo < /dev/tty").start().waitFor();
        } catch (Exception ignored) {}

        System.out.print("$ ");
        System.out.flush();

        StringBuilder inputBuilder = new StringBuilder();
        int tabCount = 0;   
        boolean seenCr = false; 

        try {
            while (true) {
                int code = System.in.read();
                if (code == -1) break;
                char c = (char) code;

                if (c == '\r') {
                    seenCr = true;
                    tabCount = 0;
                    System.out.print("\n");
                    System.out.flush();
                    
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    
                    processAndExecute(inputLine);
                    reapJobs(System.out, false);
                    
                    System.out.print("$ ");
                    System.out.flush();
                } else if (c == '\n') {
                    if (seenCr) {
                        seenCr = false; 
                    } else {
                        tabCount = 0;
                        System.out.print("\n");
                        System.out.flush();
                        
                        String inputLine = inputBuilder.toString();
                        inputBuilder.setLength(0);
                        
                        processAndExecute(inputLine);
                        reapJobs(System.out, false);
                        
                        System.out.print("$ ");
                        System.out.flush();
                    }
                } else if (c == '\t') {
                    seenCr = false;
                    String currentInput = inputBuilder.toString();
                    
                    String firstWord = "";
                    if (!currentInput.trim().isEmpty()) {
                        firstWord = currentInput.trim().split("\\s+")[0];
                    }

                    // ==========================================================
                    // PROGRAMMABLE COMPLETION INTERCEPTION
                    // ==========================================================
                    if (!firstWord.isEmpty() && completionSpecs.containsKey(firstWord)) {
                        boolean inputAdvanced = false;
                        try {
                            String completerScript = completionSpecs.get(firstWord);
                            
                            String inputForArgs = currentInput.stripLeading();
                            boolean endsWithSpace = inputForArgs.endsWith(" ") || inputForArgs.endsWith("\t");
                            String[] typedWords = inputForArgs.trim().split("\\s+");
                            
                            String argv1 = firstWord;
                            String argv2 = "";
                            String argv3 = "";
                            
                            if (typedWords.length > 0 && !typedWords[0].isEmpty()) {
                                if (endsWithSpace) {
                                    argv2 = "";
                                    argv3 = typedWords[typedWords.length - 1];
                                } else {
                                    argv2 = typedWords[typedWords.length - 1];
                                    if (typedWords.length >= 2) {
                                        argv3 = typedWords[typedWords.length - 2];
                                    }
                                }
                            }

                            ProcessBuilder pbCompleter = new ProcessBuilder(completerScript, argv1, argv2, argv3);
                            Map<String, String> env = pbCompleter.environment();
                            env.put("COMP_LINE", currentInput);
                            env.put("COMP_POINT", String.valueOf(currentInput.length()));
                            
                            Process pCompleter = pbCompleter.start();
                            
                            BufferedReader reader = new BufferedReader(new InputStreamReader(pCompleter.getInputStream()));
                            List<String> scriptMatches = new ArrayList<>();
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (!line.trim().isEmpty()) {
                                    scriptMatches.add(line.trim());
                                }
                            }
                            pCompleter.waitFor();
                            
                            Collections.sort(scriptMatches);
                            
                            if (scriptMatches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (scriptMatches.size() == 1) {
                                String completedWord = scriptMatches.get(0);
                                int toDelete = argv2.length();
                                if (toDelete > 0) {
                                    inputBuilder.setLength(inputBuilder.length() - toDelete);
                                    for (int i = 0; i < toDelete; i++) {
                                        System.out.print("\b \b");
                                    }
                                }
                                String completion = completedWord + " ";
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(scriptMatches);
                                if (lcp.length() > argv2.length()) {
                                    String completion = lcp.substring(argv2.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0;
                                    inputAdvanced = true;
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < scriptMatches.size(); i++) {
                                            System.out.print(scriptMatches.get(i));
                                            if (i < scriptMatches.size() - 1) {
                                                System.out.print("  ");
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        } catch (Exception e) {
                            System.out.print("\u0007");
                            System.out.flush();
                            tabCount = 0;
                        }
                        if (!inputAdvanced && tabCount == 0) {
                            tabCount = 0;
                        }
                    } else {
                        // ==========================================================
                        // FALLBACK TO STANDARD COMPLETION LOGIC
                        // ==========================================================
                        int lastSpace = currentInput.lastIndexOf(' ');
                        
                        if (lastSpace == -1) {
                            List<String> matches = new ArrayList<>();
                            for (String builtin : BUILTINS) {
                                if (builtin.startsWith(currentInput)) {
                                    matches.add(builtin);
                                }
                            }
                            
                            String pathEnv = System.getenv("PATH");
                            if (pathEnv != null && !pathEnv.isEmpty()) {
                                String[] directories = pathEnv.split(":");
                                for (String dirPath : directories) {
                                    File dir = new File(dirPath);
                                    if (dir.exists() && dir.isDirectory()) {
                                        File[] files = dir.listFiles();
                                        if (files != null) {
                                            for (File file : files) {
                                                if (file.isFile() && file.canExecute()) {
                                                    String name = file.getName();
                                                    if (name.startsWith(currentInput) && !matches.contains(name)) {
                                                        matches.add(name);
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            
                            Collections.sort(matches);
                            
                            if (matches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (matches.size() == 1) {
                                String completion = matches.get(0).substring(currentInput.length()) + " ";
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(matches);
                                if (lcp.length() > currentInput.length()) {
                                    String completion = lcp.substring(currentInput.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0;
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < matches.size(); i++) {
                                            System.out.print(matches.get(i));
                                            if (i < matches.size() - 1) {
                                                System.out.print("  ");
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        } else {
                            String fullToken = currentInput.substring(lastSpace + 1);
                            List<String> matches = new ArrayList<>();
                            String filePrefix = "";
                            File targetDir = null;

                            if (fullToken.contains("/")) {
                                int lastSlash = fullToken.lastIndexOf('/');
                                String dirPart = fullToken.substring(0, lastSlash + 1);
                                filePrefix = fullToken.substring(lastSlash + 1);
                                
                                targetDir = new File(dirPart);
                                if (!targetDir.isAbsolute()) {
                                    targetDir = new File(currentWorkingDirectory, dirPart);
                                }
                            } else {
                                filePrefix = fullToken;
                                targetDir = new File(currentWorkingDirectory);
                            }
                            
                            if (targetDir.exists() && targetDir.isDirectory()) {
                                File[] files = targetDir.listFiles();
                                if (files != null) {
                                    for (File file : files) {
                                        if (file.getName().startsWith(filePrefix)) {
                                            matches.add(file.getName());
                                        }
                                    }
                                }
                            }
                            
                            Collections.sort(matches);
                            
                            if (matches.isEmpty()) {
                                System.out.print("\u0007");
                                System.out.flush();
                                tabCount = 0;
                            } else if (matches.size() == 1) {
                                String matchedName = matches.get(0);
                                File matchedFile = new File(targetDir, matchedName);
                                String completion = matchedName.substring(filePrefix.length());
                                
                                if (matchedFile.isDirectory()) {
                                    completion += "/";
                                } else {
                                    completion += " ";
                                }
                                
                                inputBuilder.append(completion);
                                System.out.print(completion);
                                System.out.flush();
                                tabCount = 0;
                            } else {
                                String lcp = findLongestCommonPrefix(matches);
                                if (lcp.length() > filePrefix.length()) {
                                    String completion = lcp.substring(filePrefix.length());
                                    inputBuilder.append(completion);
                                    System.out.print(completion);
                                    System.out.flush();
                                    tabCount = 0; 
                                } else {
                                    if (tabCount == 0) {
                                        System.out.print("\u0007");
                                        System.out.flush();
                                        tabCount = 1;
                                    } else {
                                        System.out.print("\n");
                                        for (int i = 0; i < matches.size(); i++) {
                                            String matchedName = matches.get(i);
                                            File matchedFile = new File(targetDir, matchedName);
                                            
                                            System.out.print(matchedName);
                                            if (matchedFile.isDirectory()) {
                                                System.out.print("/");
                                            }
                                            
                                            if (i < matches.size() - 1) {
                                                System.out.print("  "); 
                                            }
                                        }
                                        System.out.print("\n$ " + currentInput);
                                        System.out.flush();
                                        tabCount = 0;
                                    }
                                }
                            }
                        }
                    }
                } else if (code == 127 || c == '\b') {
                    seenCr = false;
                    tabCount = 0; 
                    if (inputBuilder.length() > 0) {
                        inputBuilder.deleteCharAt(inputBuilder.length() - 1);
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                } else {
                    seenCr = false;
                    tabCount = 0; 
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
        if (strings == null || strings.isEmpty()) {
            return "";
        }
        String prefix = strings.get(0);
        for (int i = 1; i < strings.size(); i++) {
            while (strings.get(i).indexOf(prefix) != 0) {
                prefix = prefix.substring(0, prefix.length() - 1);
                if (prefix.isEmpty()) {
                    return "";
                }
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
            } final {
                if (closeOutOnExit) {
                    try { out.close(); } catch (Exception ignored) {}
                }
                try { in.close(); } catch (Exception ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void reapJobs(PrintStream outStream, boolean showAllBuiltin) {
        for (Job job : activeJobs) {
            if (job.status.equals("Running") && !job.process.isAlive()) {
                job.status = "Done";
            }
        }

        List<Job> finishedJobs = new ArrayList<>();
        for (int i = 0; i < activeJobs.size(); i++) {
            Job job = activeJobs.get(i);

            String marker = " ";
            if (i == activeJobs.size() - 1) {
                marker = "+";
            } else if (i == activeJobs.size() - 2) {
                marker = "-";
            }

            if (showAllBuiltin) {
                String cmdToShow = job.command;
                if (job.status.equals("Running")) {
                    cmdToShow += " &";
                }
                outStream.println("[" + job.id + "]" + marker + "  " + job.status + "                 " + cmdToShow);
                if (job.status.equals("Done")) {
                    finishedJobs.add(job);
                }
            } else {
                if (job.status.equals("Done")) {
                    outStream.println("[" + job.id + "]" + marker + "  " + job.status + "                 " + job.command);
                    finishedJobs.add(job);
                }
            }
        }
        activeJobs.removeAll(finishedJobs);
    }

    private static void executeBuiltin(List<String> tokens, PrintStream outStream, PrintStream errStream) {
        String command = tokens.get(0);
        if (command.equals("echo")) {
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
        } else if (command.equals("complete")) {
            if (tokens.size() > 2 && tokens.get(1).equals("-p")) {
                String targetCmd = tokens.get(2);
                if (completionSpecs.containsKey(targetCmd)) {
                    outStream.println("complete -C '" + completionSpecs.get(targetCmd) + "' " + targetCmd);
                } else {
                    outStream.println("complete: " + targetCmd + ": no completion specification");
                }
            } else if (tokens.size() > 2 && tokens.get(1).equals("-r")) {
                String targetCmd = tokens.get(2);
                completionSpecs.remove(targetCmd);
            } else if (tokens.size() > 3 && tokens.get(1).equals("-C")) {
                String path = tokens.get(2);
                String targetCmd = tokens.get(3);
                completionSpecs.put(targetCmd, path);
            }
        } else if (command.equals("jobs")) {
            reapJobs(outStream, true);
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
        }
    }

    private static void processAndExecute(String inputLine) {
        String input = inputLine.trim();
        if (input.isEmpty()) return;

        List<String> tokens = parseArguments(input);
        if (tokens.isEmpty()) return;

        // FIXED: Declare command clearly in the method scope to prevent compilation errors
        String command = tokens.get(0);

        // Detect and Extract Background Execution Token (&)
        boolean isBackground = false;
        if (tokens.get(tokens.size() - 1).equals("&")) {
            isBackground = true;
            tokens.remove(tokens.size() - 1);
        }
        if (tokens.isEmpty()) return;

        // Detect and Extract Redirection & Append Operators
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

        // Group tokens into structural pipeline segments cleanly split on "|"
        List<List<String>> stages = new ArrayList<>();
        List<String> currentStage = new ArrayList<>();
        for (String token : tokens) {
            if (token.equals("|")) {
                stages.add(currentStage);
                currentStage = new ArrayList<>();
            } else {
                currentStage.add(token);
            }
        }
        stages.add(currentStage);

        // Routing references for standard outputs
        PrintStream outStream = System.out;
        PrintStream errStream = System.err;
        FileOutputStream fosOut = null;
        FileOutputStream fosErr = null;
        
        if (isRedirect && BUILTINS.contains(stages.get(stages.size() - 1).get(0))) {
            try {
                File outFile = new File(redirectFile);
                if (!outFile.isAbsolute()) return;
                if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
                fosOut = new FileOutputStream(outFile, isAppend);
                outStream = new PrintStream(fosOut);
            } catch (Exception ignored) {}
        }

        if (isRedirectStderr && BUILTINS.contains(stages.get(stages.size() - 1).get(0))) {
            try {
                File errFile = new File(redirectStderrFile);
                if (!errFile.isAbsolute()) return;
                if (errFile.getParentFile() != null) errFile.getParentFile().mkdirs();
                fosErr = new FileOutputStream(errFile, isAppendStderr);
                errStream = new PrintStream(fosErr);
            } catch (Exception ignored) {}
        }

        // Handle single command fast paths for state-mutating builtins (cd, exit)
        if (stages.size() == 1) {
            List<String> stageTokens = stages.get(0);
            String stageCmd = stageTokens.get(0);
            if (stageCmd.equals("exit")) {
                System.exit(0);
            }
            if (BUILTINS.contains(stageCmd)) {
                executeBuiltin(stageTokens, outStream, errStream);
                if (fosOut != null) outStream.close();
                if (fosErr != null) errStream.close();
                return;
            }
        }

        // ==========================================================
        // ASYNCHRONOUS PIPELINE EXECUTION LOOPS
        // ==========================================================
        InputStream currentIn = null; 

        for (int i = 0; i < stages.size(); i++) {
            List<String> stageTokens = stages.get(i);
            if (stageTokens.isEmpty()) continue;
            
            String stageCmd = stageTokens.get(0);
            boolean isLast = (i == stages.size() - 1);
            
            PipedOutputStream pipeOut = null;
            InputStream nextIn = null;
            if (!isLast) {
                pipeOut = new PipedOutputStream();
                try {
                    nextIn = new PipedInputStream(pipeOut);
                } catch (Exception ignored) {}
            }
            
            InputStream targetIn = currentIn;
            OutputStream targetOut = isLast ? outStream : pipeOut;
            PrintStream targetPrintOut = new PrintStream(targetOut);
            PrintStream targetPrintErr = isLast ? errStream : System.err;
            
            if (BUILTINS.contains(stageCmd)) {
                final PipedOutputStream finalPipeOut = pipeOut;
                Thread builtinThread = new Thread(() -> {
                    executeBuiltin(stageTokens, targetPrintOut, targetPrintErr);
                    targetPrintOut.flush();
                    if (finalPipeOut != null) {
                        try { finalPipeOut.close(); } catch (Exception ignored) {}
                    }
                });
                builtinThread.start();
                if (isLast) {
                    try { builtinThread.join(); } catch (Exception ignored) {}
                }
            } else {
                String commandPath = stageCmd.contains("/") ? stageCmd : getPath(stageCmd);
                if (commandPath != null) {
                    try {
                        List<String> bashCmd = new ArrayList<>();
                        bashCmd.add("bash");
                        bashCmd.add("-c");
                        bashCmd.add("exec -a \"$1\" \"$2\" \"${@:3}\"");
                        bashCmd.add("bash");
                        bashCmd.add(stageCmd);
                        bashCmd.add(commandPath);
                        for (int j = 1; j < stageTokens.size(); j++) {
                            bashCmd.add(stageTokens.get(j));
                        }
                        
                        ProcessBuilder pb = new ProcessBuilder(bashCmd);
                        pb.directory(new File(currentWorkingDirectory));
                        
                        if (targetIn == null) {
                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        } else {
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (isLast) {
                            if (isRedirect) {
                                File outFile = new File(redirectFile);
                                if (!outFile.isAbsolute()) return;
                                if (isAppend) {
                                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                                } else {
                                    pb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                                }
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (isLast && isRedirectStderr) {
                            File errFile = new File(redirectStderrFile);
                            if (!errFile.isAbsolute()) return;
                            if (isAppendStderr) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.to(errFile));
                            }
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                        
                        Process process = pb.start();
                        
                        if (targetIn != null) {
                            copyStreamAsync(targetIn, process.getOutputStream(), true);
                        }
                        if (!isLast) {
                            copyStreamAsync(process.getInputStream(), targetOut, true);
                        }
                        
                        if (isLast) {
                            if (isBackground) {
                                int jobId = 1;
                                if (!activeJobs.isEmpty()) {
                                    int maxId = 0;
                                    for (Job j : activeJobs) {
                                        if (j.id > maxId) maxId = j.id;
                                    }
                                    jobId = maxId + 1;
                                }

                                String cleanJobCmd = inputLine.trim();
                                int lastAmp = cleanJobCmd.lastIndexOf('&');
                                if (lastAmp != -1) {
                                    cleanJobCmd = cleanJobCmd.substring(0, lastAmp).trim();
                                }

                                Job job = new Job(jobId, process, cleanJobCmd, "Running");
                                activeJobs.add(job);
                                
                                System.out.println("[" + job.id + "] " + process.pid());
                                System.out.flush();
                            } else {
                                process.waitFor();
                            }
                        }
                    } catch (Exception e) {
                        System.out.println(stageCmd + ": command not found");
                    }
                } else {
                    System.out.println(stageCmd + ": command not found");
                }
            }
            currentIn = nextIn;
        }

        if (command.equals("fg") && !tokens.isEmpty()) {
            Job targetJob = null;
            if (tokens.size() > 1) {
                String arg = tokens.get(1);
                int targetId = -1;
                try {
                    if (arg.startsWith("%")) targetId = Integer.parseInt(arg.substring(1));
                    else targetId = Integer.parseInt(arg);
                    for (Job job : activeJobs) {
                        if (job.id == targetId) {
                            targetJob = job;
                            break;
                        }
                    }
                } catch (NumberFormatException ignored) {}
            } else {
                if (!activeJobs.isEmpty()) targetJob = activeJobs.get(activeJobs.size() - 1);
            }

            if (targetJob != null) {
                outStream.println(targetJob.command);
                try { targetJob.process.waitFor(); } catch (Exception ignored) {}
                activeJobs.remove(targetJob);
            } else {
                errStream.println("fg: no such job");
            }
        }

        if (fosOut != null) try { fosOut.close(); } catch (Exception ignored) {}
        if (fosErr != null) try { fosErr.close(); } catch (Exception ignored) {}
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