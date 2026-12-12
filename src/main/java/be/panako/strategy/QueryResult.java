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

/** A match or empty result. All times are in seconds. */
public class QueryResult {

	/** Query file or window. */
	public final String queryPath;
	/** Match start in the query. */
	public final double queryStart;
	/** Match end in the query. */
	public final double queryStop;
	
	//ref info
	/** Matched ID, or null. */
	public final String refIdentifier;
	/** Matched file, or null. */
	public final String refPath;
	/** Match start in the reference. */
	public final double refStart;
	/** Match end in the reference. */
	public final double refStop;
	
	/** Number of matching fingerprints for Olaf and Panako, or -1 for no match. */
	public final double score;
	/** Time ratio. A value of 1.0 indicates unchanged speed. */
	public final double timeFactor;
	/** Frequency ratio. A value of 1.0 indicates unchanged pitch. */
	public final double frequencyFactor;
	/** Fraction of matched seconds containing hits. */
	public final double percentOfSecondsWithMatches;

	/**
	 * Create a result.
	 * @param queryPath query file or window
	 * @param queryStart query start
	 * @param queryStop query end
	 * @param refPath reference file
	 * @param refIdentifier reference ID
	 * @param refStart reference start
	 * @param refStop reference end
	 * @param score match score
	 * @param timeFactor speed ratio
	 * @param frequencyFactor pitch ratio
	 * @param percentOfSecondsWithMatches coverage fraction
	 */
	public QueryResult(String queryPath,
					   double queryStart,
					   double queryStop,
					   String refPath,
					   String refIdentifier,
					   double refStart,
					   double refStop,
					   double score,
					   double timeFactor,
					   double frequencyFactor,
					   double percentOfSecondsWithMatches){
		this.queryPath = queryPath;
		this.queryStart = queryStart;
		this.queryStop = queryStop;
		
		this.refPath = refPath;
		this.refIdentifier = refIdentifier;
		this.refStart = refStart;
		this.refStop = refStop;
		
		this.score = score;
		this.timeFactor=timeFactor;
		this.frequencyFactor = frequencyFactor;
		
		this.percentOfSecondsWithMatches = percentOfSecondsWithMatches;
	}

	/**
	 * Report a query without matches.
	 * @param query query path
	 * @param queryStart start in seconds
	 * @param queryStop end in seconds
	 * @return empty result
	 */
	public static QueryResult emptyQueryResult(String query,double queryStart,double queryStop){
		return new QueryResult(query,queryStart,queryStop,null, null, -1, -1,-1,-1,-1,0);
	}
}
