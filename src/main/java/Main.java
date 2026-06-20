private static File findExecutable(String cmd) {
    String pathEnv = System.getenv("PATH");

    for (String path : pathEnv.split(File.pathSeparator)) {
        File file = new File(path, cmd);

        if (file.exists() && file.canExecute()) {
            return file;
        }
    }

    return null;
}