package com.ashley.blockmigrator.migration;

import com.ashley.blockmigrator.migration.palette.PaletteMigrator;

/** A failed migration must not reach vanilla's destructive unknown-ID fallback. */
public final class MigrationLoadException extends IllegalStateException {
    public MigrationLoadException(String message,Throwable cause) {super(message,cause);}
    public static void requireComplete(PaletteMigrator.ChunkOutcome outcome,String dimension,int x,int z) {
        if(outcome.aborted())throw new MigrationLoadException("Migration blocked chunk "+dimension+" "+x+","+z
                +" before decoding: "+outcome.errors().stream().limit(5).toList(),null);
    }
}
