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



package be.panako.cli;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.logging.Logger;

import org.reflections.Reflections;

import be.panako.strategy.QueryResult;
import be.panako.strategy.Strategy;
import be.panako.util.Config;
import be.panako.util.Key;
import be.panako.util.Trie;

/**
 * The main starting point for the application. Does some argument parsing and
 * delegates to the right sub-applications.
 * 
 * @author Joren Six
 */
public class Panako {
	
	private final static Logger LOG = Logger.getLogger(Panako.class.getName());
	
	/**
	 * @deprecated Monitoring accepts files only.
	 */
	@Deprecated
	public final static String DEFAULT_MICROPHONE = "DEFAULT_MICROPHONE";
	
	/**
	 * A map of applications, maps the name of the application to the instance.
	 */
	private final transient Map<String, Application> applications;
	/**
	 * For autocomplete, use a trie;
	 */
	private final Trie applicationTrie;

	/**
	 * Create a new Panako application
	 */
	public Panako() {
		//makes sure number formatting is always the same
		java.util.Locale.setDefault(Locale.US);
		 
		//Initialize configuration:
		Config.getInstance();
		
		// Initializes the CLI application list.
		applications = new TreeMap<>();
		
		//for auto completion
		applicationTrie = new Trie();
		registerApplications();
	}
	
	 /**
	 * Registers a list of CLI applications.
	 */
	private void registerApplications() {
		final List<Application> applicationList = new ArrayList<Application>();

		//find all Application classes instantiate and add to list
		Reflections reflections = new Reflections("be.panako.cli");
		Set<Class<? extends Application>> modules =   reflections.getSubTypesOf(be.panako.cli.Application.class);
		for(Class<? extends Application> module : modules) {
			try {
				applicationList.add((Application) module.getDeclaredConstructor().newInstance());
			} catch (Exception e) {
				//should not happen, instantiation should not be a problem
				e.printStackTrace();
			}
		}
		
		for (final Application application : applicationList) {
			applications.put(application.name(), application);
			applicationTrie.insert(application.name());
		}
	}

	private void startApplication(String[] arguments) {
		String application = "config";
		String[] applicationArguments = {};
		arguments = filterAndSetConfigurationArguments(arguments);
		if (arguments.length > 0) {
			application = arguments[0];
			applicationArguments = new String[arguments.length - 1];
			for (int i = 1; i < arguments.length; i++) {
				applicationArguments[i - 1] = arguments[i];
			}
		}
		if (arguments.length == 1 && containsHelpArgument(arguments)) {
			printApplications();
		} else if (containsVersionArgument(arguments)) {
			printVersion();
		}else{
			actuallyStartApplication(application,applicationArguments);
		}
	}
	
	/**
	 * Prints version information found in the manifest file.
	 */
	private void printVersion() {
		try (InputStream input = Panako.class.getResourceAsStream("/META-INF/MANIFEST.MF")) {
			Attributes attr = input == null ? new Attributes() : new Manifest(input).getMainAttributes();
			String version = attr.getValue("Build-Version");
			System.out.println("Panako Acoustic Fingerprinting");
			System.out.println("  Version: " + (version == null ? "development" : version));
		} catch (IOException e) {
			throw new IllegalStateException("Cannot read the Panako manifest", e);
		}
	}

	private void printApplications() {
		System.out.println("Usage: panako [KEY=value ...] command [arguments ...]");
		applications.forEach((name, app) -> System.out.println("\t" + name + "\t" + app.description()));
	}

	private void actuallyStartApplication(String application, String[] applicationArguments) {
		if (!applications.containsKey(application)) {
			Collection<String> completions = applicationTrie.autoComplete(application);
			//found one match, it is the application to start
			if(completions.size()==1){
				application = completions.iterator().next();
			}
		}
		
		Application app = applications.get(application);
		if (app == null) {
			System.err.println("Unknown or ambiguous command '" + application + "'");
			printApplications();
		} else if (containsHelpArgument(applicationArguments)) {
			app.printHelp();
		} else if (app.needsStorage() && !Strategy.getInstance().isStorageAvailable()) {
			throw new IllegalStateException("Storage not available");
		} else {
			LOG.info("Starting Panako application " + app.name());
			app.run(applicationArguments);
		}
	}

	// Split only on the first equals sign. FFmpeg and ffprobe options can contain more.
	private String[] filterAndSetConfigurationArguments(String[] arguments) {
		List<String> remaining = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (Key key : Key.values()) {
			keys.add(key.name());
		}
		for (String argument : arguments) {
			String[] pair = argument.split("=", 2);
			if (pair.length == 2 && keys.contains(pair[0])) {
				Config.set(Key.valueOf(pair[0]), pair[1]);
			} else {
				remaining.add(argument);
			}
		}
		return remaining.toArray(new String[0]);
	}

	private boolean containsHelpArgument(String[] args){
		boolean containsHelp = false;
		for(String argument : args){
			containsHelp = containsHelp 
			|| argument.equalsIgnoreCase("-h") 
			|| argument.equalsIgnoreCase("--help");
		}
		return containsHelp;
	}
	
	private boolean containsVersionArgument(String[] args){
		boolean containsVersion = false;
		for(String argument : args){
			containsVersion = containsVersion 
			|| argument.equalsIgnoreCase("-v") 
			|| argument.equalsIgnoreCase("--version");
		}
		return containsVersion;
	}

	/**
	 * Print a query result in a standard format to stdout.
	 * @param r The result
	 * @param task The task number
	 * @param taskTotal The total number of tasks.
	 */
	public static void printQueryResult(QueryResult r,int task, int taskTotal){
		String taskInfo = String.format("%d ; %d ; ", task,taskTotal);
		String queryInfo = String.format("%s ; %.3f ; %.3f ; "     ,r.queryPath,r.queryStart   ,r.queryStop);
		String refInfo = String.format("%s ; %s ; %.3f ; %.3f ; "  ,r.refPath  ,r.refIdentifier,r.refStart       ,r.refStop);
		String matchInfo = String.format("%.0f ; %.3f %% ; %.3f %%; %.2f",r.score    , r.timeFactor  ,r.frequencyFactor, r.percentOfSecondsWithMatches);
		System.out.println(taskInfo + queryInfo+refInfo+matchInfo);
	}

	/**
	 * Print a query result
	 * @param r The query result to print to std out
	 */
	public static void printQueryResult(QueryResult r){
		printQueryResult(r, 0, 0);
	}

	/**
	 * The header to interpret a query result print
	 */
	public static void printQueryResultHeader(){
		String header;
		header = "Index; Total ; Query path;Query start (s);Query stop (s); Match path;Match id; Match start (s); Match stop (s); Match score; Time factor (%); Frequency factor(%); Seconds with match (%)";
		System.out.println(header);
	}

	/**
	 * Starts the Panako application. It is the main (and only) entry point.
	 * @param args The command line arguments
	 */
	public static void main(String[] args) {
		//Initialize Panako
		Panako panako = new Panako();
		//Run a the application
		panako.startApplication(args);
	}
}
