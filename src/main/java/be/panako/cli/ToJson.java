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

import be.panako.strategy.Strategy;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/** Export a recording or batch as one JSON document. */
class ToJson extends Application {
	@Override
	public void run(String... args) {
		List<File> files = getFilesFromArguments(args);
		if (files.isEmpty()) {
			printHelp();
			return;
		}

		Strategy strategy = Strategy.getInstance();
		// Finishing the encoders must not close the caller's stdout.
		OutputStream output = new FilterOutputStream(System.out) {
			@Override public void close() throws IOException { flush(); }
			@Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); }
		};
		if (hasArgument("-b64", args) || hasArgument("--base64", args)) {
			output = new DeflaterOutputStream(Base64.getEncoder().wrap(output));
		}
		try (Writer writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8))) {
			if (files.size() > 1) writer.write('[');
			for (int i = 0; i < files.size(); i++) {
				if (i > 0) writer.write(',');
				strategy.writeJson(files.get(i).getAbsolutePath(), writer);
			}
			if (files.size() > 1) writer.write(']');
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot write fingerprint JSON", e);
		}
		System.out.println();
	}

	@Override
	protected boolean checkFile(String path) {
		File file = new File(path);
		if (!file.isFile() || !file.canRead() || !super.checkFile(path)) {
			throw new IllegalArgumentException("Cannot export " + path);
		}
		return true;
	}

	@Override
	public String description() {
		return "Export Olaf or Panako fingerprints as JSON. Use --base64 for zlib-compressed Base64.";
	}

	@Override
	public String synopsis() {
		return "[-b64|--base64] audio_file...";
	}

	@Override
	public boolean needsStorage() { return false; }

	@Override
	public boolean writesToStorage() { return false; }
}
