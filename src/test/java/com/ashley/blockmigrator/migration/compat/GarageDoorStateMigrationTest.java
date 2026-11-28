package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Map;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GarageDoorStateMigrationTest {
    @Test void closedBottomBecomesMiddleAndOpenBottomBecomesAir() {
        for(String colour:new String[]{"white","silver","gray","black"})for(String facing:new String[]{"north","south","east","west"})for(String open:new String[]{"true","false"})for(String powered:new String[]{"true","false"}) {
            var state=BlockStateTag.of("mcwdoors:garage_"+colour+"_door",Map.of("part",StringTag.valueOf("bottom"),"facing",StringTag.valueOf(facing),"open",StringTag.valueOf(open),"powered",StringTag.valueOf(powered)));
            var next=GarageDoorStateMigration.migrate(state);assertEquals("bottom",state.propertyValue("part"));
            if(open.equals("true"))assertEquals(BlockStateTag.of("minecraft:air",Map.of()),next);
            else {assertEquals("middle",next.propertyValue("part"));assertEquals(state.id(),next.id());
                for(String key:new String[]{"facing","open","powered"})assertEquals(state.propertyValue(key),next.propertyValue(key));}
            assertEquals(next,GarageDoorStateMigration.migrate(next));
        }
    }
    @Test void openMiddleBecomesAirButTopAndClosedMiddleStay() {
        for(String colour:new String[]{"white","silver","gray","black"}) {
            var state=BlockStateTag.of("mcwdoors:garage_"+colour+"_door",Map.of("part",StringTag.valueOf("middle"),"open",StringTag.valueOf("true")));
            assertEquals("minecraft:air",GarageDoorStateMigration.migrate(state).id());
            for(String part:new String[]{"top","middle"})for(String open:new String[]{"false","true"}) {
                if(part.equals("middle")&&open.equals("true"))continue;
                state=BlockStateTag.of("mcwdoors:garage_"+colour+"_door",Map.of("part",StringTag.valueOf(part),"open",StringTag.valueOf(open)));
                assertSame(state,GarageDoorStateMigration.migrate(state));
            }
        }
    }
    @Test void validPartsAndOtherMultiblocksRemainUntouched() {
        for(String part:new String[]{"top","middle"}) {
            var state=BlockStateTag.of("mcwdoors:garage_white_door",Map.of("part",StringTag.valueOf(part)));assertSame(state,GarageDoorStateMigration.migrate(state));
        }
        var state=BlockStateTag.of("other:garage",Map.of("part",StringTag.valueOf("bottom")));assertSame(state,GarageDoorStateMigration.migrate(state));
    }
}
