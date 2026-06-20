import java.io.*;
import java.util.*;

public class Main {
    private static boolean running = true;
    
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        
        while (running) {
            System.out.print("$ ");
            String input = scanner.nextLine();
            
            if (input.trim().isEmpty()) {
                continue;
            }
            
            // Parse the command
            List<String> tokens = parseCommand(input);
            
            if (tokens.isEmpty()) {
                continue;
            }
            
            // Execute the command
            executeCommand(tokens);
        }
        
        scanner.close();
    }
    
    public static List<String> parseCommand(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder currentToken = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            
            // Handle backslash outside quotes
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    // Add the next character literally (even if it's a special character)
                    currentToken.append(input.charAt(i + 1));
                    i++; // Skip the next character since we already processed it
                } else {
                    // Backslash at end of input - treat as literal backslash
                    currentToken.append(c);
                }
                continue;
            }
            
            // Handle single quotes
            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }
            
            // Handle double quotes
            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }
            
            // Handle spaces (token separators) - only outside quotes
            if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                if (currentToken.length() > 0) {
                    tokens.add(currentToken.toString());
                    currentToken = new StringBuilder();
                }
                continue;
            }
            
            // Regular character - add to current token
            currentToken.append(c);
        }
        
        // Add the last token if there is one
        if (currentToken.length() > 0) {
            tokens.add(currentToken.toString());
        }
        
        return tokens;
    }
    
    public static void executeCommand(List<String> tokens) {
        if (tokens.isEmpty()) {
            return;
        }
        
        String command = tokens.get(0);
        
        // Handle built-in commands
        switch (command) {
            case "exit":
                running = false;
                return;
                
            case "echo":
                handleEcho(tokens);
                return;
                
            case "pwd":
                handlePwd();
                return;
                
            case "cd":
                handleCd(tokens);
                return;
                
            case "type":
                handleType(tokens);
                return;
                
            default:
                // Execute external command
                executeExternalCommand(tokens);
                break;
        }
    }
    
    private static void handleEcho(List<String> tokens) {
        StringBuilder output = new StringBuilder();
        
        // Start from index 1 to skip "echo" command itself
        for (int i = 1; i < tokens.size(); i++) {
            if (i > 1) {
                output.append(" ");
            }
            output.append(tokens.get(i));
        }
        
        System.out.println(output.toString());
    }
    
    private static void handlePwd() {
        System.out.println(System.getProperty("user.dir"));
    }
    
    private static void handleCd(List<String> tokens) {
        if (tokens.size() < 2) {
            // cd to home directory
            String home = System.getenv("HOME");
            if (home != null) {
                System.setProperty("user.dir", home);
            }
            return;
        }
        
        String path = tokens.get(1);
        
        // Handle home directory
        if (path.equals("~")) {
            String home = System.getenv("HOME");
            if (home != null) {
                System.setProperty("user.dir", home);
            }
            return;
        }
        
        try {
            File dir = new File(path);
            
            // If path is not absolute, resolve it against current directory
            if (!dir.isAbsolute()) {
                dir = new File(System.getProperty("user.dir"), path);
            }
            
            // Check if directory exists
            if (dir.exists() && dir.isDirectory()) {
                // Get the canonical path (resolves . and ..)
                String canonicalPath = dir.getCanonicalPath();
                System.setProperty("user.dir", canonicalPath);
            } else {
                System.out.println("cd: " + path + ": No such file or directory");
            }
        } catch (IOException e) {
            System.out.println("cd: " + path + ": No such file or directory");
        }
    }
    
    private static void handleType(List<String> tokens) {
        if (tokens.size() < 2) {
            return;
        }
        
        String cmd = tokens.get(1);
        
        // Check if it's a built-in command
        switch (cmd) {
            case "exit":
            case "echo":
            case "pwd":
            case "cd":
            case "type":
                System.out.println(cmd + " is a shell builtin");
                return;
        }
        
        // Check if it's an external command in PATH
        String path = findCommandInPath(cmd);
        if (path != null) {
            System.out.println(cmd + " is " + path);
        } else {
            System.out.println(cmd + ": not found");
        }
    }
    
    private static String findCommandInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        
        String[] paths = pathEnv.split(File.pathSeparator);
        for (String dir : paths) {
            File file = new File(dir, command);
            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        
        return null;
    }
    
    private static void executeExternalCommand(List<String> tokens) {
        try {
            // Build the process command
            ProcessBuilder processBuilder = new ProcessBuilder(tokens);
            processBuilder.redirectErrorStream(true);
            
            Process process = processBuilder.start();
            
            // Read and print the output
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                System.out.println(line);
            }
            
            // Wait for the process to complete
            process.waitFor();
            
        } catch (IOException e) {
            System.out.println(tokens.get(0) + ": command not found");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}import java.io.*;
import java.util.*;

public class Main {
    private static boolean running = true;
    
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        
        while (running) {
            System.out.print("$ ");
            String input = scanner.nextLine();
            
            if (input.trim().isEmpty()) {
                continue;
            }
            
            // Parse the command
            List<String> tokens = parseCommand(input);
            
            if (tokens.isEmpty()) {
                continue;
            }
            
            // Execute the command
            executeCommand(tokens);
        }
        
        scanner.close();
    }
    
    public static List<String> parseCommand(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder currentToken = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            
            // Handle backslash outside quotes
            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    // Add the next character literally (even if it's a special character)
                    currentToken.append(input.charAt(i + 1));
                    i++; // Skip the next character since we already processed it
                } else {
                    // Backslash at end of input - treat as literal backslash
                    currentToken.append(c);
                }
                continue;
            }
            
            // Handle single quotes
            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }
            
            // Handle double quotes
            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }
            
            // Handle spaces (token separators) - only outside quotes
            if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                if (currentToken.length() > 0) {
                    tokens.add(currentToken.toString());
                    currentToken = new StringBuilder();
                }
                continue;
            }
            
            // Regular character - add to current token
            currentToken.append(c);
        }
        
        // Add the last token if there is one
        if (currentToken.length() > 0) {
            tokens.add(currentToken.toString());
        }
        
        return tokens;
    }
    
    public static void executeCommand(List<String> tokens) {
        if (tokens.isEmpty()) {
            return;
        }
        
        String command = tokens.get(0);
        
        // Handle built-in commands
        switch (command) {
            case "exit":
                running = false;
                return;
                
            case "echo":
                handleEcho(tokens);
                return;
                
            case "pwd":
                handlePwd();
                return;
                
            case "cd":
                handleCd(tokens);
                return;
                
            case "type":
                handleType(tokens);
                return;
                
            default:
                // Execute external command
                executeExternalCommand(tokens);
                break;
        }
    }
    
    private static void handleEcho(List<String> tokens) {
        StringBuilder output = new StringBuilder();
        
        // Start from index 1 to skip "echo" command itself
        for (int i = 1; i < tokens.size(); i++) {
            if (i > 1) {
                output.append(" ");
            }
            output.append(tokens.get(i));
        }
        
        System.out.println(output.toString());
    }
    
    private static void handlePwd() {
        System.out.println(System.getProperty("user.dir"));
    }
    
    private static void handleCd(List<String> tokens) {
        if (tokens.size() < 2) {
            // cd to home directory
            String home = System.getenv("HOME");
            if (home != null) {
                System.setProperty("user.dir", home);
            }
            return;
        }
        
        String path = tokens.get(1);
        
        // Handle home directory
        if (path.equals("~")) {
            String home = System.getenv("HOME");
            if (home != null) {
                System.setProperty("user.dir", home);
            }
            return;
        }
        
        try {
            File dir = new File(path);
            
            // If path is not absolute, resolve it against current directory
            if (!dir.isAbsolute()) {
                dir = new File(System.getProperty("user.dir"), path);
            }
            
            // Check if directory exists
            if (dir.exists() && dir.isDirectory()) {
                // Get the canonical path (resolves . and ..)
                String canonicalPath = dir.getCanonicalPath();
                System.setProperty("user.dir", canonicalPath);
            } else {
                System.out.println("cd: " + path + ": No such file or directory");
            }
        } catch (IOException e) {
            System.out.println("cd: " + path + ": No such file or directory");
        }
    }
    
    private static void handleType(List<String> tokens) {
        if (tokens.size() < 2) {
            return;
        }
        
        String cmd = tokens.get(1);
        
        // Check if it's a built-in command
        switch (cmd) {
            case "exit":
            case "echo":
            case "pwd":
            case "cd":
            case "type":
                System.out.println(cmd + " is a shell builtin");
                return;
        }
        
        // Check if it's an external command in PATH
        String path = findCommandInPath(cmd);
        if (path != null) {
            System.out.println(cmd + " is " + path);
        } else {
            System.out.println(cmd + ": not found");
        }
    }
    
    private static String findCommandInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        
        String[] paths = pathEnv.split(File.pathSeparator);
        for (String dir : paths) {
            File file = new File(dir, command);
            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        
        return null;
    }
    
    private static void executeExternalCommand(List<String> tokens) {
        try {
            // Build the process command
            ProcessBuilder processBuilder = new ProcessBuilder(tokens);
            processBuilder.redirectErrorStream(true);
            
            Process process = processBuilder.start();
            
            // Read and print the output
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                System.out.println(line);
            }
            
            // Wait for the process to complete
            process.waitFor();
            
        } catch (IOException e) {
            System.out.println(tokens.get(0) + ": command not found");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}