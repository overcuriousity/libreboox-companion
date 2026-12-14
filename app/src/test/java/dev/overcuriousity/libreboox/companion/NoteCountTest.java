package dev.overcuriousity.libreboox.companion;
import java.util.List;import org.json.JSONObject;import org.junit.Test;import static org.junit.Assert.*;
public class NoteCountTest {
 static Integer[] row(Integer type,Integer status){return new Integer[]{type,status};}

 @Test public void liveNotebooksAndFoldersAreCounted(){
  NoteCount c=NoteCount.count(List.of(row(1,1),row(1,1),row(0,1),row(1,1)));
  assertEquals(3,c.notebooks);assertEquals(1,c.folders);
 }
 @Test public void theTrashAndUnknownRowsDoNotCount(){
  NoteCount c=NoteCount.count(List.of(row(1,0),row(1,2),row(0,0),row(7,1),row(null,1),new Integer[0]));
  assertEquals(0,c.notebooks);assertEquals(0,c.folders);
 }
 @Test public void withoutAStatusColumnEveryRowIsLive(){
  NoteCount c=NoteCount.count(List.of(row(1,null),row(0,null)));
  assertEquals(1,c.notebooks);assertEquals(1,c.folders);
 }
 @Test public void theBodyCarriesNumbersOnly()throws Exception {
  JSONObject b=NoteCount.body(new NoteCount(6,1),1_800_000_000_000L);
  assertEquals(6,b.getInt("notebooks"));assertEquals(1,b.getInt("folders"));assertEquals(1_800_000_000_000L,b.getLong("measuredAt"));
  assertEquals(3,b.length());
 }
 @Test public void anUnreadableNotesAppSendsNullCounts()throws Exception {
  JSONObject b=NoteCount.body(null,5);
  assertTrue(b.isNull("notebooks"));assertTrue(b.isNull("folders"));assertEquals(5,b.getLong("measuredAt"));
 }
 @Test public void theCountIsSentToTheNotesRoute(){
  assertEquals("https://h.example/api/v1/companion/notes",ServerClient.url("https://h.example","notes"));
 }
}
