import java.io.File;
import java.util.Scanner;

public class Main {

    private static File findExecutable(String cmd) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String path : paths) {
            File file = new File(path, cmd);

            if (file.exists() && file.canExecute()) {
                return file;
            }
        }

        return null;
    }

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        File currentDirectory = new File(System.getProperty("user.dir"));

        while (true) {
            System.out.print("$ ");

            String command = sc.nextLine();

            // exit
            if (command.equals("exit")) {
                break;
            }

            // cd
            if (command.startsWith("cd ")) {
                String path = command.substring(3);

                File dir;

                if (path.equals("~")) {
                    dir = new File(System.getenv("HOME"));
                } else if (path.startsWith("/")) {
                    dir = new File(path);
                } else {
                    dir = new File(currentDirectory, path);
                }

                dir = dir.getCanonicalFile();

                if (dir.exists() && dir.isDirectory()) {
                    currentDirectory = dir;
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

                continue;
            }

            // pwd
            if (command.equals("pwd")) {
                System.out.println(currentDirectory.getAbsolutePath());
                continue;
            }

            // echo
            if (command.startsWith("echo ")) {
                System.out.println(command.substring(5));
                continue;
            }

            // type
            if (command.startsWith("type ")) {
                String cmd = command.substring(5);

                if (cmd.equals("echo")
                        || cmd.equals("exit")
                        || cmd.equals("type")
                        || cmd.equals("pwd")
                        || cmd.equals("cd")) {

                    System.out.println(cmd + " is a shell builtin");
                } else {
                    File executable = findExecutable(cmd);

                    if (executable != null) {
                        System.out.println(cmd + " is " + executable.getAbsolutePath());
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }

                continue;
            }

            // external commands
            String[] parts = command.split(" ");

            File executable = findExecutable(parts[0]);

            if (executable != null) {
                ProcessBuilder pb = new ProcessBuilder(parts);
                pb.directory(currentDirectory);
                pb.inheritIO();

                Process process = pb.start();
                process.waitFor();
            } else {
                System.out.println(parts[0] + ": command not found");
            }
        }

        sc.close();
    }
}