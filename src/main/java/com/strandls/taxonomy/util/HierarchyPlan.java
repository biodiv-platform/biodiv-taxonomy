package com.strandls.taxonomy.util;

import java.util.List;
import java.util.Map;

/** Works out where a CLEAN name's hierarchy in a batch upload sheet differs from the stored one. */
public final class HierarchyPlan {

	private HierarchyPlan() {
	}

	/**
	 * Joins the stored paths ("rank:Name#id|rank:Name#id", or "#Name" for a new
	 * taxon), highest rank first, into the path given by the sheet. A taxon whose
	 * sheet parent is not among its stored ancestors is added to moves (id -> new
	 * path). Stored ranks the sheet doesn't mention are kept.
	 */
	public static String build(List<String> ranks, List<String> storedPaths, Map<String, String> moves) {
		String path = "";
		for (int i = 0; i < storedPaths.size(); i++) {
			String stored = storedPaths.get(i).replace("|", ";");
			if (stored.startsWith("#")) {
				if (!path.isEmpty()) {
					path += ";" + ranks.get(i) + ":" + stored.substring(1) + "#";
				}
				continue;
			}
			String node = lastNode(stored);
			String parent = lastNode(path);
			int at = (";" + stored).indexOf(";" + parent + ";");
			if (path.isEmpty()) {
				path = stored;
			} else if (at >= 0) {
				path += stored.substring(at + parent.length());
			} else {
				path += ";" + node;
				moves.put(node.substring(node.lastIndexOf('#') + 1), path);
			}
		}
		return path;
	}

	private static String lastNode(String path) {
		return path.substring(path.lastIndexOf(';') + 1);
	}
}
