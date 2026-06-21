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
    private static final List<String> BUILTINS = Arrays.asList("exit", "echo", "type", "pwd", "cd", "complete", "jobs", "fg", "history");
    
    // Static map to store registered completion specifications (command -> completerPath)
    private static final Map<String, String> completionSpecs = new HashMap<>();

    // Static structures to keep track of background jobs and command history
    private static final List<Job> activeJobs = new ArrayList<>();
    private static final List<String> historyList = new ArrayList<>();
    
    // Track our current cursor history index position globally (-1 means inactive)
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

                // ==========================================================
                // ANSI ESCAPE CHARACTER SEQUENCE INTERCEPTION
                // ==========================================================
                if (code == 27) { // 27 is the Escape character ('\u001b')
                    int next1 = System.in.read();
                    int next2 = System.in.read();
                    
                    if (next1 == '[' && next2 == 'A') { // Up Arrow Code Sequence Detected
                        if (!historyList.isEmpty()) {
                            // Cycle backward through the history records array layout
                            if (historyIndex == -1) {
                                historyIndex = historyList.size() - 1;
                            } else if (historyIndex > 0) {
                                historyIndex--;
                            }
                            
                            // 1. Visually sweep away current input layout typed on screen
                            int currentLen = inputBuilder.length();
                            for (int i = 0; i < currentLen; i++) {
                                System.out.print("\b \b");
                            }
                            
                            // 2. Fetch target string from history list array
                            String targetHistory = historyList.get(historyIndex);
                            inputBuilder.setLength(0);
                            inputBuilder.append(targetHistory);
                            
                            // 3. Re-render the recalled history string on screen
                            System.out.print(targetHistory);
                            System.out.flush();
                        }
                    }
                    tabCount = 0;
                    seenCr = false;
                    continue; // Skip appending the special escape boundary characters to the user input builder
                }

                if (c == '\r') {
                    seenCr = true;
                    tabCount = 0;
                    System.out.print("\n");
                    System.out.flush();
                    
                    String inputLine = inputBuilder.toString();
                    inputBuilder.setLength(0);
                    historyIndex = -1; // Reset navigation lookup tracking on entry submit
                    
                    String expandedLine = inputLine;
                    boolean isExpanded = false;
                    
                    if (inputLine.trim().equals("!!")) {
                        if (!historyList.isEmpty()) {
                            expandedLine = historyList.get(historyList.size() - 1);
                            isExpanded = true;
                        }
                    } else if (inputLine.trim().startsWith("!") && inputLine.trim().length() > 1) {
                        String numStr = inputLine.trim().substring(1);
                        if (numStr.matches("\\d+")) {
                            int idx = Integer.parseInt(numStr) - 1;
                            if (idx >= 0 && idx < historyList.size()) {
                                expandedLine = historyList.get(idx);
                                isExpanded = true;
                            }
                        }
                    }
                    
                    if (isExpanded) {
                        System.out.println(expandedLine);
                        System.out.flush();
                    }
                    
                    if (!expandedLine.trim().isEmpty()) {
                        historyList.add(expandedLine);
                    }
                    
                    processAndExecute(expandedLine);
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
                        historyIndex = -1;
                        
                        String expandedLine = inputLine;
                        boolean isExpanded = false;
                        
                        if (inputLine.trim().equals("!!")) {
                            if (!historyList.isEmpty()) {
                                expandedLine = historyList.get(historyList.size() - 1);
                                isExpanded = true;
                            }
                        } else if (inputLine.trim().startsWith("!") && inputLine.trim().length() > 1) {
                            String numStr = inputLine.trim().substring(1);
                            if (numStr.matches("\\d+")) {
                                int idx = Integer.parseInt(numStr) - 1;
                                if (idx >= 0 && idx < historyList.size()) {
                                    expandedLine = historyList.get(idx);
                                    isExpanded = true;
                                }
                            }
                        }
                        
                        if (isExpanded) {
                            System.out.println(expandedLine);
                            System.out.flush();
                        }
                        
                        if (!expandedLine.trim().isEmpty()) {
                            historyList.add(expandedLine);
                        }
                        
                        processAndExecute(expandedLine);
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
                                if (lcp.length