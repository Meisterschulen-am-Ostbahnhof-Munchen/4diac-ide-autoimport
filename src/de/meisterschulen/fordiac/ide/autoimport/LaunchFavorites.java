/*
 * Copyright (c) 2026 Meisterschulen am Ostbahnhof Muenchen
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package de.meisterschulen.fordiac.ide.autoimport;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.debug.ui.DebugUITools;
import org.eclipse.debug.ui.ILaunchGroup;
import org.osgi.framework.Bundle;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Makes shared launch configurations that carry the attribute
 * {@code org.eclipse.debug.ui.favoriteGroups} show up as favorites in the Run, Debug
 * and External Tools drop-downs.
 *
 * <p>
 * Eclipse only applies that attribute while it restores its launch history, and it
 * skips the restore completely when the history file
 * ({@code .metadata/.plugins/org.eclipse.debug.ui/launchConfigurationHistory.xml})
 * does not exist yet - which is always the case in a freshly cloned workspace. So the
 * favorites of the repository never appear. This class
 * <ol>
 * <li>creates the history file with an empty {@code <favorites/>} entry for every
 * launch group (or adds missing groups to an existing file) before the history is
 * loaded, and</li>
 * <li>loads the history right after the import, so Eclipse checks the favorites of
 * all launch configurations - including the ones just imported - and saves the
 * result on shutdown.</li>
 * </ol>
 * Only public API is used; favorites the user removes via "Organize Favorites" stay
 * removed because Eclipse then deletes the attribute from the configuration.
 */
final class LaunchFavorites {

	static final String HISTORY_FILE = "launchConfigurationHistory.xml"; //$NON-NLS-1$
	private static final String DEBUG_UI = "org.eclipse.debug.ui"; //$NON-NLS-1$

	private LaunchFavorites() {
	}

	/** Before the import: make sure Eclipse will check the favorites on restore. */
	static void prepareHistory() throws Exception {
		final Bundle bundle = Platform.getBundle(DEBUG_UI);
		if (bundle == null) {
			return;
		}
		final File file = Platform.getStateLocation(bundle).append(HISTORY_FILE).toFile();
		final Set<String> groups = new HashSet<>();
		for (final ILaunchGroup g : DebugUITools.getLaunchGroups()) {
			if (g.isPublic()) { // Eclipse keeps a history only for public groups
				groups.add(g.getIdentifier());
			}
		}
		if (ensureGroups(file, groups)) {
			AutoImport.log(IStatus.INFO,
					"Launch history prepared for favorites: " + file, null); //$NON-NLS-1$
		}
	}

	/** After the import: load the launch history now (applies the favorites). */
	static void loadHistory() {
		final ILaunchGroup[] groups = DebugUITools.getLaunchGroups();
		if (groups.length > 0) {
			DebugUITools.getLastLaunch(groups[0].getIdentifier()); // loads all histories once
		}
	}

	/**
	 * Creates {@code file} or adds every missing {@code launchGroup} (and missing
	 * {@code favorites} element). Existing entries are never changed.
	 *
	 * @return {@code true} if the file was written
	 */
	static boolean ensureGroups(final File file, final Set<String> groupIds) throws Exception {
		final DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
		f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); //$NON-NLS-1$
		final DocumentBuilder b = f.newDocumentBuilder();
		final Document doc;
		Element root;
		if (file.isFile()) {
			doc = b.parse(file);
			root = doc.getDocumentElement();
			if (root == null || !"launchHistory".equalsIgnoreCase(root.getNodeName())) { //$NON-NLS-1$
				return false; // unknown content - leave it alone
			}
		} else {
			doc = b.newDocument();
			root = doc.createElement("launchHistory"); //$NON-NLS-1$
			doc.appendChild(root);
		}
		boolean changed = !file.isFile();
		final Set<String> present = new HashSet<>();
		final NodeList children = root.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			final Node n = children.item(i);
			if (n instanceof final Element e && "launchGroup".equals(e.getNodeName())) { //$NON-NLS-1$
				present.add(e.getAttribute("id")); //$NON-NLS-1$
				if (e.getElementsByTagName("favorites").getLength() == 0) { //$NON-NLS-1$
					e.appendChild(doc.createElement("favorites")); //$NON-NLS-1$
					changed = true;
				}
			}
		}
		for (final String id : groupIds.stream().sorted().toList()) {
			if (!present.contains(id)) {
				final Element g = doc.createElement("launchGroup"); //$NON-NLS-1$
				g.setAttribute("id", id); //$NON-NLS-1$
				g.appendChild(doc.createElement("mruHistory")); //$NON-NLS-1$
				g.appendChild(doc.createElement("favorites")); //$NON-NLS-1$
				root.appendChild(g);
				changed = true;
			}
		}
		if (!changed) {
			return false;
		}
		file.getParentFile().mkdirs();
		final Transformer t = TransformerFactory.newInstance().newTransformer();
		t.setOutputProperty(OutputKeys.INDENT, "yes"); //$NON-NLS-1$
		t.setOutputProperty(OutputKeys.ENCODING, "UTF-8"); //$NON-NLS-1$
		t.transform(new DOMSource(doc), new StreamResult(file));
		return true;
	}
}
