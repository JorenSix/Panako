/***************************************************************************
*                                                                          *
* Panako - acoustic fingerprinting                                         *
* Copyright (C) 2014 - 2022 - Joren Six / IPEM                             *
*                                                                          *
* This program is free software: you can redistribute it and/or modify     *
* it under the terms of the GNU Affero General Public License as           *
* published by the Free Software Foundation, either version 3 of the       *
* License, or (at your option) any later version.                          *
*                                                                          *
* This program is distributed in the hope that it will be useful,          *
* but WITHOUT ANY WARRANTY; without even the implied warranty of           *
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the            *
* GNU Affero General Public License for more details.                      *
*                                                                          *
* You should have received a copy of the GNU Affero General Public License *
* along with this program.  If not, see <http://www.gnu.org/licenses/>     *
*                                                                          *
****************************************************************************
*    ______   ________   ___   __    ________   ___   ___   ______         *
*   /_____/\ /_______/\ /__/\ /__/\ /_______/\ /___/\/__/\ /_____/\        *
*   \:::_ \ \\::: _  \ \\::\_\\  \ \\::: _  \ \\::.\ \\ \ \\:::_ \ \       *
*    \:(_) \ \\::(_)  \ \\:. `-\  \ \\::(_)  \ \\:: \/_) \ \\:\ \ \ \      *
*     \: ___\/ \:: __  \ \\:. _    \ \\:: __  \ \\:. __  ( ( \:\ \ \ \     *
*      \ \ \    \:.\ \  \ \\. \`-\  \ \\:.\ \  \ \\: \ )  \ \ \:\_\ \ \    *
*       \_\/     \__\/\__\/ \__\/ \__\/ \__\/\__\/ \__\/\__\/  \_____\/    *
*                                                                          *
****************************************************************************
*                                                                          *
*                              Panako                                      *
*                       Acoustic Fingerprinting                            *
*                                                                          *
****************************************************************************/



package be.panako.strategy;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.Set;
import java.util.function.BiConsumer;
import be.panako.util.AudioFileUtils;

import org.reflections.Reflections;

import be.panako.util.Config;
import be.panako.util.Key;

/** Indexes audio and matches queries against stored fingerprints. */
public abstract class Strategy {

	/** Creates a strategy. */
	public  Strategy(){}

	/**
	 * Index a recording.
	 * @param resource audio path
	 * @param description recording label
	 * @return estimated duration in seconds
	 */
	public abstract double store(String resource, String description);

	/**
	 * Remove a recording and its fingerprints.
	 * @param resource audio path
	 * @return estimated duration in seconds
	 */
	public abstract double delete(String resource);

	/**
	 * Find matches, highest score first.
	 * @param query audio path
	 * @param maxNumberOfResults result limit
	 * @param avoid excluded IDs
	 * @param handler receives matches or an empty result
	 */
	public abstract void query(String query, int maxNumberOfResults,Set<Integer> avoid, QueryResultHandler handler);

	/**
	 * Query each complete window of a recording.
	 * @param query audio path
	 * @param maxNumberOfResults limit per window
	 * @param avoid excluded IDs
	 * @param handler receives results per window
	 */
	public abstract void monitor(String query,int maxNumberOfResults,Set<Integer> avoid,QueryResultHandler handler);
	
	/**
	 * Visit complete monitoring windows.
	 * @param query audio path
	 * @param window receives start and length in seconds
	 */
	protected static void forEachWindow(String query, BiConsumer<Integer, Integer> window) {
		int overlap = Config.getInt(Key.MONITOR_OVERLAP);
		int length = Config.getInt(Key.MONITOR_STEP_SIZE);
		if (overlap < 0 || overlap >= length) {
			throw new IllegalArgumentException("Require 0 <= MONITOR_OVERLAP < MONITOR_STEP_SIZE");
		}
		double duration = AudioFileUtils.audioFileDurationInSeconds(new File(query));
		for (int start = 0; start + length <= duration; start += length - overlap) {
			window.accept(start, length);
		}
	}

	/**
	 * Check index membership.
	 * @param resource audio path
	 * @return whether the identifier is indexed
	 */
	public abstract boolean hasResource(String resource);

	/**
	 * Check storage availability.
	 * @return true if ready
	 */
	public abstract boolean isStorageAvailable();
	
	/** Print index statistics. */
	public abstract void printStorageStatistics();
	

	private static Strategy strategy;

	/**
	 * Select the configured strategy on first use.
	 * @return the shared strategy
	 * @throws IllegalArgumentException for an unknown strategy
	 */
	public static synchronized Strategy getInstance(){
		if(strategy == null){
			Reflections reflections = new Reflections("be.panako.strategy");
			Set<Class<? extends Strategy>> modules =   reflections.getSubTypesOf(be.panako.strategy.Strategy.class);
			String configuredStrategyName = Config.get(Key.STRATEGY);
			
			for (Class<? extends Strategy> module : modules) {
				if (configuredStrategyName.equalsIgnoreCase(classToName(module))) {
					try {
						strategy = module.getDeclaredConstructor().newInstance();
						break;
					} catch (ReflectiveOperationException e) {
						throw new IllegalStateException("Cannot initialize strategy " + configuredStrategyName, e);
					}
				}
			}
			if (strategy == null) throw new IllegalArgumentException("Unknown strategy " + configuredStrategyName);
		}
		return strategy;
	}
	
	private static String classToName(Class<? extends Strategy> c){
		//fully qualified name
		String name = c.getCanonicalName();
		//unqualified name
		name = name.substring(name.lastIndexOf('.')+1);
		//lower case first letter
		name = name.substring(0,1).toLowerCase() + name.substring(1);
		
		return name.replace("Strategy", "");
	}

	/**
	 * Resolve a recording.
	 * @param filename audio path
	 * @return internal identifier
	 */
	public abstract String resolve(String filename);


	/**
	 * Print extracted fingerprints.
	 * @param path audio path
	 * @param sonicVisualizerOutput use spectrum output
	 * @param printOnlyEPs print only Olaf event points
	 */
	public abstract void print(String path, boolean sonicVisualizerOutput, boolean printOnlyEPs);

	/**
	 * Export a recording without using the index.
	 * @param path audio path
	 * @return fingerprint JSON
	 */
	public String toJson(String path) {
		StringWriter output = new StringWriter();
		try {
			writeJson(path, output);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return output.toString();
	}

	/**
	 * Stream one recording as JSON.
	 * @param path audio path
	 * @param output caller-owned writer
	 * @throws IOException on write failure
	 */
	public void writeJson(String path, Writer output) throws IOException {
		throw new UnsupportedOperationException("JSON export requires STRATEGY=OLAF or STRATEGY=PANAKO");
	}

	/** Remove all entries from the active storage. */
	public abstract void clear();

	/**
	 * Look up an indexed recording.
	 * @param path audio path
	 * @return formatted metadata
	 */
	public abstract String metadata(String path);

}
