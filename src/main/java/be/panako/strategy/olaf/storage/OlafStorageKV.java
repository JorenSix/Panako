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


package be.panako.strategy.olaf.storage;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lmdbjava.Cursor;
import org.lmdbjava.Dbi;
import org.lmdbjava.DbiFlags;
import org.lmdbjava.Env;
import org.lmdbjava.GetOp;
import org.lmdbjava.SeekOp;
import org.lmdbjava.Stat;
import org.lmdbjava.Txn;

import be.panako.cli.Application;
import be.panako.util.Config;
import be.panako.util.FileUtils;
import be.panako.util.Key;

/**
 * A key value store which is persisted to disk.
 * It is basically a B-Tree like structure.
 */
public class OlafStorageKV implements OlafStorage {
	
	/**
	 * The single instance of the storage.
	 */
	private static OlafStorageKV instance;

	/**
	 * A mutex for synchronization purposes
	 */
	private static final Object  mutex = new Object();

	/**
	 * Using a singleton pattern.
	 * @return Returns or creates a storage instance. This should be a thread
	 *         safe operation.
	 */
	public synchronized static OlafStorageKV getInstance() {
		if (instance == null) {
			synchronized (mutex) {
				if (instance == null) {
					instance = new OlafStorageKV();
				}
			}
		}
		return instance;
	}
		
	final Dbi<ByteBuffer> fingerprints;
	final Dbi<ByteBuffer> resourceMap;
	final Env<ByteBuffer> env;
	
	private final ThreadLocal<List<long[]>> storeQueue = ThreadLocal.withInitial(ArrayList::new);
	private final ThreadLocal<List<long[]>> deleteQueue = ThreadLocal.withInitial(ArrayList::new);
	private final ThreadLocal<List<Long>> queryQueue = ThreadLocal.withInitial(ArrayList::new);

	/**
	 * Create a new instance of the key value store.
	 * It uses the default configuration for paths and file locations.
	 * If a store is not present it is created.
	 */
	public OlafStorageKV() {
		String folder = Config.get(Key.OLAF_LMDB_FOLDER);
		folder = FileUtils.expandHomeDir(folder);
		
		if(!new File(folder).exists()) {
			FileUtils.mkdirs(folder);
		}
		if(!new File(folder).exists()) {
			throw new RuntimeException("Could not create LMDB folder: " + folder);
		}

		
		env =  org.lmdbjava.Env.create()
        .setMapSize(1024L * 1024L * 1024L * 1024L)//1 TB max!
        .setMaxDbs(2)
        .setMaxReaders(Application.availableProcessors())
        .open(new File(folder));
		
		final String fingerprintName = "olaf_fingerprints";
		fingerprints = env.openDbi(fingerprintName, DbiFlags.MDB_CREATE, DbiFlags.MDB_INTEGERKEY, DbiFlags.MDB_DUPSORT, DbiFlags.MDB_DUPFIXED);
		
		final String resourceName = "olaf_resource_map";		
		resourceMap = env.openDbi(resourceName,DbiFlags.MDB_CREATE, DbiFlags.MDB_INTEGERKEY);
		
	}

	/**
	 * Close the environment (move this to interface?)
	 */
	public void close() {
		synchronized (OlafStorageKV.class) {
			env.close();
			if (instance == this) instance = null;
		}
	}
	
	
	/* (non-Javadoc)
	 * @see be.panako.strategy.olaf.storage.OlafStorage#storeMetadata(long, java.lang.String, float, int)
	 */
	@Override
	public void storeMetadata(long resourceID,String resourcePath,float duration, int fingerprints) {
		final ByteBuffer key = ByteBuffer.allocateDirect(8);
		byte[] resourcePathBytes = resourcePath.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		final ByteBuffer val = ByteBuffer.allocateDirect(resourcePathBytes.length + 16); 
		key.putLong(resourceID).flip();
		
		val.putFloat(duration);
		val.putInt(fingerprints);
	    val.put(resourcePathBytes).flip();
	    
	    resourceMap.put(key, val);
	}
	
	@Override
	public OlafResourceMetadata getMetadata(long resourceID) {
		
		OlafResourceMetadata metadata = null;
	    
		try (Txn<ByteBuffer> txn = env.txnRead()) {
			final ByteBuffer key = ByteBuffer.allocateDirect(8);
			key.putLong(resourceID).flip();
			
		    final ByteBuffer found = resourceMap.get(txn, key);
		    
		    if(found != null) {
		    	metadata = new OlafResourceMetadata();
		    	final ByteBuffer fetchedVal = txn.val();
		    	metadata.duration = fetchedVal.getFloat();
		    	metadata.numFingerprints = fetchedVal.getInt();
		    	metadata.path = StandardCharsets.UTF_8.decode(fetchedVal).toString();
		    	metadata.identifier =(int) resourceID;
		    }
		}
		
		return metadata;    
	}
	
	/* (non-Javadoc)
	 * @see be.panako.strategy.olaf.storage.OlafStorage#addToStoreQueue(long, int, int)
	 */
	@Override
	public void addToStoreQueue(long fingerprintHash, int resourceIdentifier, int t1) {
		long[] data = {fingerprintHash,resourceIdentifier,t1};
		storeQueue.get().add(data);
	}
	
	/* (non-Javadoc)
	 * @see be.panako.strategy.olaf.storage.OlafStorage#processStoreQueue()
	 */
	@Override	
	public void processStoreQueue() {
		List<long[]> queue = storeQueue.get();
		storeQueue.remove();
		
		if (queue.isEmpty())
			return;
		
		
		try (Txn<ByteBuffer> txn = env.txnWrite()) {
			ByteBuffer key = ByteBuffer.allocateDirect(Long.BYTES).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			ByteBuffer value = ByteBuffer.allocateDirect(2 * Integer.BYTES);
			try (Cursor<ByteBuffer> cursor = fingerprints.openCursor(txn)) {
				for (long[] data : queue) {
					key.clear().putLong(data[0]).flip();
					value.clear();
					for (int i = 1; i < data.length; i++) value.putInt((int) data[i]);
					cursor.put(key, value.flip());
				}
			}
			txn.commit();
		}
	}

	@Override
	public void clearStoreQueue() {
		storeQueue.remove();
	}
	
	public void addToDeleteQueue(long key, int val1, int val2) {
		long[] data = {key,val1,val2};
		deleteQueue.get().add(data);
	}
	
	public void processDeleteQueue() {
		List<long[]> queue = deleteQueue.get();
		deleteQueue.remove();
		if (queue.isEmpty()) return;

		try (Txn<ByteBuffer> txn = env.txnWrite()) {
			ByteBuffer key = ByteBuffer.allocateDirect(Long.BYTES).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			ByteBuffer value = ByteBuffer.allocateDirect(2 * Integer.BYTES);
			for (long[] data : queue) {
				key.clear().putLong(data[0]).flip();
				value.clear();
				for (int i = 1; i < data.length; i++) value.putInt((int) data[i]);
				fingerprints.delete(txn, key, value.flip());
			}
			txn.commit();
		}
	}
	
	public void addToQueryQueue(long queryHash) {
		queryQueue.get().add(queryHash);
	}



	
	public void processQueryQueue(Map<Long,List<OlafHit>> matchAccumulator,int range,Set<Integer> resourcesToAvoid) {
		
		List<Long> queue = queryQueue.get();
		queryQueue.remove();
		
		if (queue.isEmpty())
			return;
		
		try (Txn<ByteBuffer> txn = env.txnRead();
		     Cursor<ByteBuffer> c = fingerprints.openCursor(txn)) {
		      
		      final ByteBuffer keyBuffer = ByteBuffer.allocateDirect(8).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		      
		      for(long originalKey : queue) {
		    	  
		    	  long startKey = originalKey - range;
		    	  long stopKey = originalKey + range;
		    	  
		    	  keyBuffer.putLong(startKey).flip();
			      
			      if(c.get(keyBuffer, GetOp.MDB_SET_RANGE)) {
			    	  long fingerprintHash =  c.key().order(java.nio.ByteOrder.LITTLE_ENDIAN).getLong();
		    		  long resourceID = c.val().getInt();
				      long t = c.val().getInt();
				      
				      //System.out.printf("Direct match: %d id %d t1 %d\n",fingerprintHash , resourceID,t);
				      
				      if(fingerprintHash <= stopKey) {
				    	  if(!resourcesToAvoid.contains((int) resourceID)) {
				    		  if(!matchAccumulator.containsKey(originalKey))
				    			  matchAccumulator.put(originalKey,new ArrayList<>());
				    		  matchAccumulator.get(originalKey).add(new OlafHit(originalKey, fingerprintHash, t, resourceID));
				    	  }
				   
					      while(true) {
					    	  while(c.seek(SeekOp.MDB_NEXT_DUP)) {
					    		  fingerprintHash =  c.key().order(java.nio.ByteOrder.LITTLE_ENDIAN).getLong();
					    		  resourceID = c.val().getInt();
							      t = c.val().getInt();
							      //System.out.printf("Dup Hash: %d id %d t1 %d\n",fingerprintHash , resourceID,t);
							      
							      if(!resourcesToAvoid.contains((int) resourceID)) {
						    		  if(!matchAccumulator.containsKey(originalKey))
						    			  matchAccumulator.put(originalKey,new ArrayList<>());
						    		  matchAccumulator.get(originalKey).add(new OlafHit(originalKey, fingerprintHash, t, resourceID));
						    	  }
						      }
						      
						      if(c.seek(SeekOp.MDB_NEXT)) {
						    	  fingerprintHash =  c.key().order(java.nio.ByteOrder.LITTLE_ENDIAN).getLong();
						    	  resourceID = c.val().getInt();
							      t = c.val().getInt();
							      if(fingerprintHash > stopKey)
							    	  break;
							      
							      //System.out.printf("Next Hash: %d id %d t1 %d\n",fingerprintHash , resourceID,t);
							      
							      
							      if(!resourcesToAvoid.contains((int) resourceID)) {
						    		  if(!matchAccumulator.containsKey(originalKey))
						    			  matchAccumulator.put(originalKey,new ArrayList<>());
						    		  matchAccumulator.get(originalKey).add(new OlafHit(originalKey, fingerprintHash, t, resourceID));
						    	  }
						      } else {
						    	  //no next found, end of db
						    	  break;
						      }
					      }
				      }
			      }
		      }
		}
		
	}

	@Override
	public void printStatistics(boolean printDetailedStats){
		long entries;
		final Stat stats;
	    try (Txn<ByteBuffer> txn = env.txnRead()) {
	      stats = fingerprints.stat(txn);
	      entries = stats.entries;
	      
	      if(printDetailedStats) {
	    	  
	    	  String folder = Config.get(Key.OLAF_LMDB_FOLDER);
	    	  String dbpath = FileUtils.combine(folder,"data.mdb");
	    	  long dbSizeInMB = new File(dbpath).length() / (1024 * 1024);
	    	  
		      System.out.printf("[MDB INDEX statistics]\n");
		      System.out.printf("=========================\n");
		      System.out.printf("> Size of database page:        %d\n", stats.pageSize);
		      System.out.printf("> Depth of the B-tree:          %d\n", stats.depth);
		      System.out.printf("> Number of items in databases: %d\n", stats.entries);
		      System.out.printf("> File size of the databases:   %dMB\n", dbSizeInMB);
		      System.out.printf("=========================\n\n");
	      }
	    }
	    
	    try (Txn<ByteBuffer> txn = env.txnRead();
		     Cursor<ByteBuffer> c = resourceMap.openCursor(txn)) {
		      
		      final ByteBuffer keyBuffer = ByteBuffer.allocateDirect(8);
		      keyBuffer.putLong(0L).flip();
		      
		      double totalDuration = 0;
		      long totalPrints = 0;
		      long totalResources = 0;
		      
		      double maxPrintsPerSecond = 0;
		      String maxPrintsPerSecondPath = "";
		      double minPrintsPerSecond = 100000;
		      String minPrintsPerSecondPath = "";
		      
		      while(c.seek(SeekOp.MDB_NEXT)) {
		    	  
		    	 //long resourceIdentifier =  c.key().getLong();
			     float duration = c.val().getFloat();
			     int numFingerprints =  c.val().getInt();
			     float printsPerSecond =  (float) numFingerprints / duration;
			     String path = StandardCharsets.UTF_8.decode(c.val()).toString();
			     
			     if(printsPerSecond > maxPrintsPerSecond) {
			    	 maxPrintsPerSecond = printsPerSecond;
			    	 maxPrintsPerSecondPath = path;
			     }
			     
			     if(printsPerSecond < minPrintsPerSecond) {
			    	 minPrintsPerSecond = printsPerSecond;
			    	 minPrintsPerSecondPath = path;
			     }
		    	 
			     //System.out.printf("> %13d   %.3fs   %7dfp   %5.1ffp/s   '%s'\n",resourceIdentifier,duration,numFingerprints,printsPerSecond,path);
			     
			     totalDuration += duration;
			     totalPrints += numFingerprints;
			     totalResources++;
		      }
		      
		      double avgPrintsPerSecond =   totalPrints / totalDuration;
		      //System.out.printf("=========================\n\n");
		      
		      System.out.printf("[MDB INDEX TOTALS]\n");
		      System.out.printf("=========================\n");
		      System.out.printf("> %d audio files \n",totalResources);
		      System.out.printf("> %.3f seconds of audio\n",totalDuration);
		      System.out.printf("> %d fingerprint hashes \n",totalPrints);
		      System.out.printf("=========================\n\n");
		      
		      System.out.printf("[MDB INDEX INFO]\n");
		      System.out.printf("=========================\n");
		      System.out.printf("> Avg prints per second: %5.1ffp/s \n",avgPrintsPerSecond);
		      System.out.printf("> Min prints per second: %5.1ffp/s '%s'\n",minPrintsPerSecond,minPrintsPerSecondPath);
		      System.out.printf("> Max prints per second: %5.1ffp/s '%s'\n",maxPrintsPerSecond,maxPrintsPerSecondPath);
		      System.out.printf("=========================\n\n");
		      
	    }
	}

	@Override
	public void deleteMetadata(long resourceID) {
		try (Txn<ByteBuffer> txn = env.txnWrite()) {
			ByteBuffer key = ByteBuffer.allocateDirect(Long.BYTES);
			key.putLong(resourceID).flip();
			resourceMap.delete(txn, key);
			txn.commit();
		}
	}

	@Override
	public void clear() {
		try (Txn<ByteBuffer> txn = env.txnWrite()) {
			fingerprints.drop(txn, false);
			resourceMap.drop(txn, false);
			txn.commit();
		}
		storeQueue.remove();
		deleteQueue.remove();
		queryQueue.remove();
	}
}
