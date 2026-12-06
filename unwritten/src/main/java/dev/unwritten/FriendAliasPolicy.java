package dev.unwritten;
import java.util.Collection;
import java.util.Optional;

/** Validates the single optional Essential friend alias before it is shown to one viewer. */
public final class FriendAliasPolicy {
 public static final int REQUEST_TIMEOUT_TICKS=200;
 public static boolean valid(String name){
  if(name==null||name.length()<3||name.length()>16)return false;
  for(int i=0;i<name.length();i++){
   char c=name.charAt(i);
   if(!((c>='A'&&c<='Z')||(c>='a'&&c<='z')||(c>='0'&&c<='9')||c=='_'))return false;
  }
  return true;
 }
 public static Optional<String> accept(String candidate,Collection<String> occupied){
  if(!valid(candidate))return Optional.empty();
  if(occupied.stream().filter(java.util.Objects::nonNull).anyMatch(name->name.equalsIgnoreCase(candidate)))return Optional.empty();
  return Optional.of(candidate);
 }
 private FriendAliasPolicy(){}
}
