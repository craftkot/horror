package dev.unwritten;
import java.util.List;
public final class FriendAliasPolicyTest {
 public static void main(String[] args){
  check(FriendAliasPolicy.REQUEST_TIMEOUT_TICKS>=20&&FriendAliasPolicy.REQUEST_TIMEOUT_TICKS<=200,"bounded asynchronous lookup timeout");
  check(FriendAliasPolicy.valid("Friend_123"),"valid username");
  check(FriendAliasPolicy.valid("abc"),"minimum length");
  check(FriendAliasPolicy.valid("1234567890123456"),"maximum length");
  check(!FriendAliasPolicy.valid(null),"null rejected");
  check(!FriendAliasPolicy.valid("ab"),"short username rejected");
  check(!FriendAliasPolicy.valid("12345678901234567"),"long username rejected");
  check(!FriendAliasPolicy.valid("friend name"),"whitespace rejected");
  check(!FriendAliasPolicy.valid("friend.name"),"punctuation rejected");
  check(!FriendAliasPolicy.valid("фriend"),"non-ASCII rejected");
  check(FriendAliasPolicy.accept("Friend_123",List.of("OtherPlayer")).orElseThrow().equals("Friend_123"),"free friend alias accepted");
  check(FriendAliasPolicy.accept("Friend_123",List.of("friend_123")).isEmpty(),"case-insensitive collision rejected");
  check(FriendAliasPolicy.accept("Friend_123",List.of("Friend_123")).isEmpty(),"exact collision rejected");
  check(FriendAliasPolicy.accept("bad name",List.of()).isEmpty(),"invalid alias rejected");
  System.out.println("FriendAliasPolicyTest OK");
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
