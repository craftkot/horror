package dev.unwritten;

/** Gradle's standalone test runner convention expects the dev.unwritten package. */
public final class EssentialFriendBridgeTest {
 public static void main(String[] args){
  dev.unwritten.client.EssentialFriendBridgeTest.main(args);
 }
 private EssentialFriendBridgeTest(){}
}
