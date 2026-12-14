package emulator;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public final class GameMigration {
	private static final String DESCRIPTOR = "kemulator-game.properties";
	private static final String PENDING = "migration-pending.properties";
	private static volatile String startedJar;
	private static volatile String redundantTemporaryJar;
	private static volatile Path redundantTemporarySuite;

	private GameMigration() {}

	public static String getTemporaryRmsFolder(String jarPath) {
		try {
			return Paths.get(Emulator.getUserPath(), "rms", hash(Paths.get(jarPath))).toString().replace('\\', '/');
		} catch (IOException e) {
			throw new IllegalStateException("Could not identify the game JAR", e);
		}
	}

	public static String getTemporaryRmsFolder(String jarPath, String legacyRoot, String vendor, String suite) {
		Path temporary = Paths.get(getTemporaryRmsFolder(jarPath));
		try {
			String suiteDirectory = encode(vendor + "_" + suite);
			Path adjacent = Paths.get(jarPath).toAbsolutePath().normalize().getParent();
			Path adjacentSuite = adjacent.resolve(suiteDirectory);
			if (Files.isDirectory(adjacentSuite) && hasChildren(adjacentSuite)) {
				Path temporarySuite = temporary.resolve(suiteDirectory);
				if (Files.isDirectory(temporarySuite) && sameTree(adjacentSuite, temporarySuite)) {
					redundantTemporaryJar = Paths.get(jarPath).toAbsolutePath().normalize().toString();
					redundantTemporarySuite = temporarySuite.toAbsolutePath().normalize();
				}
				try {
					upgradeAdjacentProject(Paths.get(jarPath), vendor, suite, AppSettings.snapshotProperties());
				} catch (IOException e) {
					e.printStackTrace();
				}
				return adjacent.toString();
			}
			Path configuredRoot = Paths.get(legacyRoot);
			Path sourceSuite = configuredRoot.resolve(suiteDirectory);
			Path targetSuite = temporary.resolve(suiteDirectory);
			if (Files.isDirectory(sourceSuite) && hasChildren(sourceSuite)) {
				importLegacySuite(sourceSuite, targetSuite, temporary.resolve("legacy-configured").resolve(suiteDirectory));
			}
			Path configuredLegacy = configuredRoot.resolve("legacy");
			Path targetLegacy = temporary.resolve("legacy");
			if (Files.isDirectory(configuredLegacy)) {
				copyLegacyRoot(configuredLegacy, targetLegacy, temporary.resolve("legacy-configured"));
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		return temporary.toString();
	}

	static void upgradeAdjacentProject(Path jar, String vendor, String suite,
			Map<String, String> config) throws IOException {
		jar = jar.toAbsolutePath().normalize();
		Path directory = jar.getParent();
		String jarHash = hash(jar);
		Properties descriptor = loadDescriptor(directory);
		descriptor.setProperty("formatVersion", "1");
		if (!descriptor.containsKey("project.id")) descriptor.setProperty("project.id", UUID.randomUUID().toString());
		descriptor.setProperty("project.name", suite == null ? "" : suite);
		descriptor.setProperty("project.vendor", vendor == null ? "" : vendor);
		descriptor.setProperty("project.rms", ".");
		String prefix = "artifact." + jarHash + ".";
		descriptor.setProperty(prefix + "file", directory.relativize(jar).toString());
		descriptor.setProperty(prefix + "rms", ".");
		for (Map.Entry<String, String> entry : config.entrySet()) {
			if (!"RMSFolder".equals(entry.getKey())) {
				descriptor.setProperty(prefix + "config." + entry.getKey(), entry.getValue());
			}
		}
		writeDescriptor(directory, descriptor);
	}

	private static void copyLegacyRoot(Path source, Path target, Path conflictCopy) throws IOException {
		if (!Files.exists(target)) {
			copyTree(source, target, false);
		} else if (!hasDifferentFileConflict(source, target)) {
			copyTree(source, target, true);
		} else if (!Files.exists(conflictCopy)) {
			copyTree(source, conflictCopy, false);
		}
	}

	private static void importLegacySuite(Path source, Path target, Path conflictCopy) throws IOException {
		if (!Files.exists(target)) {
			copyTree(source, target, false);
			return;
		}
		if (!hasDifferentFileConflict(source, target)) {
			copyTree(source, target, true);
			return;
		}
		if (Files.exists(conflictCopy)) return;
		copyTree(source, conflictCopy, false);
	}

	public static String getRmsFolder(String jarPath) {
		try {
			String hash = hash(Paths.get(jarPath));
			Properties descriptor = loadDescriptor(Paths.get(jarPath).toAbsolutePath().getParent());
			String relative = descriptor.getProperty("artifact." + hash + ".rms");
			if (relative != null) {
				Path project = Paths.get(jarPath).toAbsolutePath().getParent().normalize();
				Path rms = project.resolve(relative).normalize();
				return rms.startsWith(project) ? rms.toString() : null;
			}
		} catch (Exception ignored) {}
		return null;
	}

	public static boolean isMigrated(String jarPath) {
		return getRmsFolder(jarPath) != null;
	}

	public static Map<String, String> loadAppConfig(String jarPath) {
		Map<String, String> config = new HashMap<>();
		try {
			String prefix = "artifact." + hash(Paths.get(jarPath)) + ".config.";
			Properties descriptor = loadDescriptor(Paths.get(jarPath).toAbsolutePath().getParent());
			for (String key : descriptor.stringPropertyNames()) {
				if (key.startsWith(prefix)) config.put(key.substring(prefix.length()), descriptor.getProperty(key));
			}
		} catch (Exception ignored) {}
		return config;
	}

	public static void saveAppConfig(String jarPath, Map<String, String> config) {
		Path jar = Paths.get(jarPath).toAbsolutePath().normalize();
		Path directory = jar.getParent();
		Path descriptorPath = directory.resolve(DESCRIPTOR);
		if (!Files.isRegularFile(descriptorPath)) return;
		try {
			String hash = hash(jar);
			Properties descriptor = loadDescriptor(directory);
			String prefix = "artifact." + hash + ".config.";
			for (String key : descriptor.stringPropertyNames().toArray(new String[0])) {
				if (key.startsWith(prefix)) descriptor.remove(key);
			}
			for (Map.Entry<String, String> entry : config.entrySet()) {
				if (!"RMSFolder".equals(entry.getKey())) descriptor.setProperty(prefix + entry.getKey(), entry.getValue());
			}
			writeDescriptor(directory, descriptor);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public static Path migrate(Path sourceJar, Path selectedDirectory, String gameName,
			String vendorName, Map<String, String> config) throws IOException {
		Path rmsPath = Paths.get(Emulator.getEmulator().getProperty().getRmsFolderPath());
		return migrate(sourceJar, selectedDirectory, gameName, vendorName, rmsPath,
				Paths.get(Emulator.getUserPath()), config);
	}

	static Path migrate(Path sourceJar, Path selectedDirectory, String gameName, String vendorName,
			Path rmsPath, Path userDataPath, Map<String, String> config) throws IOException {
		sourceJar = sourceJar.toRealPath();
		String jarHash = hash(sourceJar);
		if (Files.exists(userDataPath.resolve(PENDING))) {
			throw new IOException("A previous game migration is still awaiting startup verification.");
		}
		Path selected = selectedDirectory.toAbsolutePath().normalize();
		Path target = Files.isRegularFile(selected.resolve(DESCRIPTOR)) || Files.isDirectory(selected) && !hasChildren(selected)
				? selected : selected.resolve(sanitize(gameName));
		boolean targetExisted = Files.exists(target);
		Path descriptorPath = target.resolve(DESCRIPTOR);
		boolean existing = Files.isRegularFile(descriptorPath);
		if (!existing && Files.exists(target) && hasChildren(target)) {
			throw new IOException("The destination folder is not empty and is not a KEmulator game project.");
		}
		if (sourceJar.startsWith(target)) {
			throw new IOException("The JAR is already inside the selected game project.");
		}

		Path sourceRms = rmsPath.toAbsolutePath().normalize();
		Properties descriptor = existing ? loadDescriptor(target) : new Properties();
		String existingJar = descriptor.getProperty("artifact." + jarHash + ".file");
		if (existingJar != null && Files.isRegularFile(target.resolve(existingJar))) {
			Path targetJar = target.resolve(existingJar);
			writePendingCleanup(sourceJar, sourceRms, jarHash, targetJar, userDataPath);
			return targetJar;
		}
		String baseRms = descriptor.getProperty("project.rms", "rms");
		String rmsRelative = baseRms;
		Path targetRms = target.resolve(baseRms);
		if (existing && hasDifferentFileConflict(sourceRms, targetRms)) {
			rmsRelative = "rms-" + jarHash.substring(0, 8);
			targetRms = target.resolve(rmsRelative);
			int suffix = 8;
			while (suffix < jarHash.length() && hasDifferentFileConflict(sourceRms, targetRms)) {
				rmsRelative = "rms-" + jarHash.substring(0, ++suffix);
				targetRms = target.resolve(rmsRelative);
			}
		}

		String sourceName = sourceJar.getFileName().toString();
		Path targetJar = target.resolve(sourceName);
		if (Files.exists(targetJar) && !hash(targetJar).equals(jarHash)) {
			int dot = sourceName.toLowerCase().endsWith(".jar") ? sourceName.length() - 4 : sourceName.length();
			targetJar = target.resolve(sourceName.substring(0, dot) + "-" + jarHash.substring(0, 8) + sourceName.substring(dot));
		}

		Path work = target.resolveSibling(target.getFileName() + ".migrating-" + UUID.randomUUID());
		boolean newProject = !existing;
		Path stagedJar = work.resolve(targetJar.getFileName());
		Path stagedRms = work.resolve(".rms");
		try {
			Files.createDirectories(work);
			Files.copy(sourceJar, stagedJar, StandardCopyOption.COPY_ATTRIBUTES);
			copyTree(sourceRms, stagedRms, false);
			if (!hash(stagedJar).equals(jarHash) || !sameTree(sourceRms, stagedRms)) {
				throw new IOException("Migration verification failed; the original files were kept.");
			}

			if (newProject) {
				Files.createDirectories(target);
			}
			Files.createDirectories(targetJar.getParent());
			if (!Files.exists(targetJar)) Files.move(stagedJar, targetJar);
			if (!Files.exists(targetRms)) {
				Files.createDirectories(targetRms.getParent());
				Files.move(stagedRms, targetRms);
			} else {
				copyTree(stagedRms, targetRms, true);
			}

			descriptor.setProperty("formatVersion", "1");
			if (!descriptor.containsKey("project.id")) descriptor.setProperty("project.id", UUID.randomUUID().toString());
			descriptor.setProperty("project.name", gameName);
			descriptor.setProperty("project.vendor", vendorName == null ? "" : vendorName);
			descriptor.setProperty("project.rms", baseRms);
			String prefix = "artifact." + jarHash + ".";
			descriptor.setProperty(prefix + "file", target.relativize(targetJar).toString());
			descriptor.setProperty(prefix + "rms", target.relativize(targetRms).toString());
			for (Map.Entry<String, String> entry : config.entrySet()) {
				if (!"RMSFolder".equals(entry.getKey())) {
					descriptor.setProperty(prefix + "config." + entry.getKey(), entry.getValue());
				}
			}
			writeDescriptor(target, descriptor);
			writePendingCleanup(sourceJar, sourceRms, jarHash, targetJar, userDataPath);
			return targetJar;
		} catch (IOException e) {
			if (newProject && Files.exists(target) && !Files.isRegularFile(descriptorPath)) {
				if (targetExisted) deleteChildren(target);
				else deleteTree(target);
			}
			throw e;
		} finally {
			deleteTree(work);
		}
	}

	public static Map<String, String> snapshotConfig() {
		return AppSettings.snapshotProperties();
	}

	public static void markGameStarted(String activeJar) {
		if (activeJar != null) startedJar = Paths.get(activeJar).toAbsolutePath().normalize().toString();
	}

	public static void cleanupRedundantTemporaryRms(String activeJar, String activeRmsRoot,
			String vendor, String suite) {
		if (activeJar == null || !Paths.get(activeJar).toAbsolutePath().normalize().toString().equals(startedJar)) return;
		cleanupRedundantTemporaryRms(activeJar, activeRmsRoot, vendor, suite, Paths.get(Emulator.getUserPath()));
	}

	static void cleanupRedundantTemporaryRms(String activeJar, String activeRmsRoot,
			String vendor, String suite, Path userDataPath) {
		try {
			Path jar = Paths.get(activeJar).toAbsolutePath().normalize();
			Path adjacentRoot = jar.getParent();
			Path activeRoot = Paths.get(activeRmsRoot).toAbsolutePath().normalize();
			if (!activeRoot.equals(adjacentRoot)) return;
			String suiteDirectory = encode(vendor + "_" + suite);
			Path activeSuite = activeRoot.resolve(suiteDirectory);
			Path temporaryRoot = userDataPath.resolve("rms").resolve(hash(jar)).toAbsolutePath().normalize();
			Path temporarySuite = temporaryRoot.resolve(suiteDirectory);
			boolean verifiedAtStartup = jar.toString().equals(redundantTemporaryJar)
					&& temporarySuite.equals(redundantTemporarySuite);
			if (!Files.isDirectory(activeSuite) || !Files.isDirectory(temporarySuite)
					|| (!verifiedAtStartup && !sameTree(activeSuite, temporarySuite))) return;
			deleteTree(temporarySuite);
			if (verifiedAtStartup) {
				redundantTemporaryJar = null;
				redundantTemporarySuite = null;
			}
			deleteEmptyParents(temporarySuite.getParent(), userDataPath.resolve("rms").toAbsolutePath().normalize());
			System.out.println("[RMS] Removed redundant temporary save " + temporarySuite);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public static void finishPendingCleanup(String activeJar) {
		finishPendingCleanup(activeJar, Paths.get(Emulator.getUserPath()));
	}

	static void finishPendingCleanup(String activeJar, Path userDataPath) {
		if (activeJar == null) return;
		Path marker = userDataPath.resolve(PENDING);
		if (!Files.isRegularFile(marker)) return;
		try {
			Properties pending = new Properties();
			try (InputStream in = Files.newInputStream(marker)) { pending.load(in); }
			Path targetJar = Paths.get(activeJar).toRealPath();
			if (!hash(targetJar).equals(pending.getProperty("targetHash"))) return;
			Path sourceJar = Paths.get(pending.getProperty("sourceJar")).toAbsolutePath().normalize();
			Path sourceRms = Paths.get(pending.getProperty("sourceRms")).toAbsolutePath().normalize();
			Path tempRoot = userDataPath.resolve("rms").resolve(pending.getProperty("sourceHash")).toAbsolutePath().normalize();
			if (sourceRms.startsWith(tempRoot) && !sourceRms.equals(Paths.get(getRmsFolder(activeJar)).toAbsolutePath().normalize())) {
				deleteTree(sourceRms);
				deleteEmptyParents(sourceRms.getParent(), tempRoot);
			}
			if (!sourceJar.equals(targetJar)) Files.deleteIfExists(sourceJar);
			AppSettings.removeJarConfig(userDataPath.resolve("midlets.ini"), sourceJar.toString(), pending.getProperty("sourceHash"));
			Files.deleteIfExists(marker);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	private static void writePendingCleanup(Path sourceJar, Path sourceRms, String sourceHash, Path targetJar, Path userDataPath) throws IOException {
		Files.createDirectories(userDataPath);
		Path marker = userDataPath.resolve(PENDING);
		if (Files.exists(marker)) throw new IOException("A previous game migration is still awaiting verification.");
		Properties pending = new Properties();
		pending.setProperty("sourceJar", sourceJar.toString());
		pending.setProperty("sourceRms", sourceRms.toString());
		pending.setProperty("sourceHash", sourceHash);
		pending.setProperty("targetHash", hash(targetJar));
		try (BufferedWriter writer = Files.newBufferedWriter(marker, StandardOpenOption.CREATE_NEW)) {
			pending.store(writer, "Pending game migration cleanup");
		}
	}

	private static Properties loadDescriptor(Path directory) throws IOException {
		Properties properties = new Properties();
		Path file = directory.resolve(DESCRIPTOR);
		if (Files.isRegularFile(file)) {
			try (InputStream in = Files.newInputStream(file)) { properties.load(in); }
		}
		return properties;
	}

	private static void writeDescriptor(Path directory, Properties properties) throws IOException {
		Path file = directory.resolve(DESCRIPTOR);
		Path temp = directory.resolve(DESCRIPTOR + ".tmp");
		try (BufferedWriter writer = Files.newBufferedWriter(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
			properties.store(writer, "KEmulator game project");
		}
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private static boolean hasDifferentFileConflict(Path source, Path target) throws IOException {
		if (!Files.isDirectory(source) || !Files.isDirectory(target)) return false;
		try (java.util.stream.Stream<Path> paths = Files.walk(source)) {
			for (Path file : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
				Path other = target.resolve(source.relativize(file));
				if (Files.isRegularFile(other) && !java.util.Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(other))) return true;
			}
		}
		return false;
	}

	private static boolean sameTree(Path source, Path target) throws IOException {
		return !hasDifferentFileConflict(source, target) && treeFilesEqual(source, target);
	}

	private static boolean treeFilesEqual(Path first, Path second) throws IOException {
		if (!Files.exists(first) || !Files.exists(second)) return Files.exists(first) == Files.exists(second);
		try (java.util.stream.Stream<Path> paths = Files.walk(first)) {
			for (Path file : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
				Path other = second.resolve(first.relativize(file));
				if (!Files.isRegularFile(other) || !java.util.Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(other))) return false;
			}
		}
		try (java.util.stream.Stream<Path> paths = Files.walk(second)) {
			for (Path file : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
				if (!Files.isRegularFile(first.resolve(second.relativize(file)))) return false;
			}
		}
		return true;
	}

	private static void copyTree(Path source, Path target, boolean merge) throws IOException {
		if (!Files.exists(source)) {
			Files.createDirectories(target);
			return;
		}
		try (java.util.stream.Stream<Path> paths = Files.walk(source)) {
			for (Path path : (Iterable<Path>) paths::iterator) {
				Path destination = target.resolve(source.relativize(path));
				if (Files.isDirectory(path)) {
					Files.createDirectories(destination);
				} else if (!merge || !Files.exists(destination)) {
					Files.createDirectories(destination.getParent());
					Files.copy(path, destination, StandardCopyOption.COPY_ATTRIBUTES);
				}
			}
		}
	}

	private static boolean hasChildren(Path directory) throws IOException {
		if (!Files.isDirectory(directory)) return false;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) { return stream.iterator().hasNext(); }
	}

	private static void deleteTree(Path path) {
		if (path == null || !Files.exists(path)) return;
		try (java.util.stream.Stream<Path> paths = Files.walk(path)) {
			paths.sorted(java.util.Comparator.reverseOrder()).forEach(item -> {
				try { Files.deleteIfExists(item); } catch (IOException ignored) {}
			});
		} catch (IOException ignored) {}
	}

	private static void deleteChildren(Path directory) {
		if (!Files.isDirectory(directory)) return;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
			for (Path child : stream) deleteTree(child);
		} catch (IOException ignored) {}
	}

	private static void deleteEmptyParents(Path path, Path stop) {
		while (path != null && path.startsWith(stop) && !path.equals(stop)) {
			try { Files.delete(path); } catch (IOException e) { return; }
			path = path.getParent();
		}
	}

	private static String sanitize(String name) {
		String clean = name == null ? "Game" : name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
		return clean.isEmpty() ? "Game" : clean;
	}

	private static String encode(String value) {
		return java.util.Base64.getEncoder().encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)).replace('/', '-');
	}

	private static String hash(Path path) throws IOException {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			try (InputStream in = Files.newInputStream(path)) {
				byte[] buffer = new byte[8192];
				int read;
				while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
			}
			StringBuilder result = new StringBuilder();
			for (byte value : digest.digest()) result.append(String.format("%02x", value));
			return result.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
