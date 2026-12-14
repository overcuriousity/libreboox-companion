package dev.overcuriousity.libreboox.companion;
import java.util.List;import org.junit.Test;import static org.junit.Assert.*;
public class BlockListTest {
 static final String SERVED="# libreboox block list (one host per line)\n# Updated: 2026-12-14\n\nindex1.boox.com\nntp1.boox.com\nen-ntp.boox.com\nopenspeech.bytedance.com\n<script>\nbad host\n";

 @Test public void parseSkipsCommentsAndJunk(){
  assertEquals(List.of("index1.boox.com","ntp1.boox.com","en-ntp.boox.com","openspeech.bytedance.com"),BlockList.parse(SERVED));
 }
 @Test public void textIsOneHostPerLine(){
  assertEquals("index1.boox.com\nopenspeech.bytedance.com\n",BlockList.text(List.of("index1.boox.com","openspeech.bytedance.com")));
 }
}
