package com.replayx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** Temporary-directory cleanup shared by ReplayX unit tests. */
public final class TestFiles {
	private TestFiles() {
	}

	public static boolean deleteTree(Path root) {
		if (root == null || !Files.exists(root)) return true;
		try (Stream<Path> walk = Files.walk(root)) {
			for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
			return true;
		} catch (IOException e) {
			return false;
		}
	}
}
