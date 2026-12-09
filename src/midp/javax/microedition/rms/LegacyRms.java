package javax.microedition.rms;

import emulator.Emulator;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Copies old KEmulator stores without consuming the original save files. */
final class LegacyRms {
	private LegacyRms() {}

	static synchronized void importStore(String name, String destination, String root)
			throws RecordStoreException {
		File target = new File(destination);
		if (new File(target, "idx").isFile()) return;
		if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) return;
		try {
			Set<File> candidates = new LinkedHashSet<File>();
			File base = new File(root).getCanonicalFile();
			find(base, name, candidates);
			find(new File(base, "legacy"), name, candidates);
			String jar = Emulator.midletJarPath;
			if (candidates.isEmpty() && jar != null) {
				File adjacent = new File(jar).getCanonicalFile().getParentFile();
				find(adjacent, name, candidates);
				find(new File(adjacent, "legacy"), name, candidates);
			}
			if (candidates.isEmpty()) return;
			if (candidates.size() > 1) {
				throw new RecordStoreException("Multiple legacy RMS stores for " + name
						+ ": " + candidates + ". Select one device directory as RMSFolder.");
			}
			File index = candidates.iterator().next();
			List<Integer> ids = readIndex(index);
			for (int id : ids) {
				if (!new File(index.getParentFile(), name + "_" + id + ".rms").isFile()) {
					throw new IOException("Missing record " + id + " in " + index);
				}
			}
			if (target.exists()) throw new IOException("Incomplete destination: " + target);
			Files.createDirectories(target.getParentFile().toPath());
			Path staging = Files.createTempDirectory(target.getParentFile().toPath(), ".rms-import-");
			for (int id : ids) {
				Files.copy(new File(index.getParentFile(), name + "_" + id + ".rms").toPath(),
						staging.resolve(id + ".rms"));
			}
			Files.copy(index.toPath(), staging.resolve("idx"));
			Files.move(staging, target.toPath());
			System.out.println("[RMS] Copied legacy store " + index + " -> " + target);
		} catch (IOException e) {
			throw new RecordStoreException("Legacy RMS import failed: " + e.getMessage());
		}
	}

	static String[] listStores(String root) {
		Set<String> stores = new LinkedHashSet<String>();
		try {
			File base = new File(root).getCanonicalFile();
			listStoresIn(base, stores);
			listStoresIn(new File(base, "legacy"), stores);
		} catch (IOException ignored) {
		}
		return stores.toArray(new String[stores.size()]);
	}

	private static void listStoresIn(File base, Set<String> stores) {
		if (!base.isDirectory()) return;
		addStoreDirectories(base, stores);
		File[] children = base.listFiles();
		if (children == null) return;
		for (File device : children) {
			if (device.isDirectory() && device.getName().matches(".+_[0-9]+x[0-9]+")) {
				addStoreDirectories(device, stores);
			}
		}
	}

	private static void addStoreDirectories(File parent, Set<String> stores) {
		File[] directories = parent.listFiles();
		if (directories == null) return;
		for (File directory : directories) {
			String name = directory.getName();
			if (!directory.isDirectory() || !name.startsWith(".") || name.length() == 1) continue;
			name = name.substring(1);
			if (new File(directory, name + ".idx").isFile()) stores.add(name);
		}
	}

	private static void find(File base, String name, Set<File> found) throws IOException {
		if (!base.isDirectory()) return;
		File direct = new File(new File(base, "." + name), name + ".idx");
		if (direct.isFile()) {
			found.add(direct.getCanonicalFile());
			return;
		}
		File[] children = base.listFiles();
		if (children == null) return;
		for (File device : children) {
			if (device.isDirectory() && device.getName().matches(".+_[0-9]+x[0-9]+")) {
				File index = new File(new File(device, "." + name), name + ".idx");
				if (index.isFile()) found.add(index.getCanonicalFile());
			}
		}
	}

	private static List<Integer> readIndex(File index) throws IOException {
		List<Integer> ids = new ArrayList<Integer>();
		try (DataInputStream in = new DataInputStream(new FileInputStream(index))) {
			int next = in.readInt();
			int count = in.readInt();
			if (next < 1 || count < 0 || index.length() != 8L + 4L * count) {
				throw new IOException("Invalid legacy index: " + index);
			}
			Set<Integer> seen = new LinkedHashSet<Integer>();
			for (int i = 0; i < count; i++) {
				int id = in.readInt();
				if (id < 1 || id >= next || !seen.add(id)) {
					throw new IOException("Invalid legacy record ID in " + index);
				}
				ids.add(id);
			}
		}
		return ids;
	}
}
