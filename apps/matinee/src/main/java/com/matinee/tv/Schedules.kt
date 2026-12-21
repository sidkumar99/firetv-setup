package com.matinee.tv

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Fixture(val key:String,val category:Int,val game:Game,val live:Boolean)
private val feeds=listOf("basketball/mens-college-basketball/teams/356","basketball/nba/teams/ny","basketball/nba/teams/chi","football/nfl/teams/chi")
private val badges=mapOf("Illinois" to "ill","Purdue" to "pur","Knicks" to "ny","Bulls" to "chi","Bears" to "bear","Packers" to "gb")
private val eastern=DateTimeFormatter.ofPattern("MMM d · h:mm a",Locale.US).withZone(ZoneId.of("America/New_York"))

fun nextGame(json:String,index:Int,now:Instant):Fixture? {
 val category=listOf(1,2,2,3)[index]
 val events=JSONObject(json).getJSONArray("events")
 var next:Pair<Instant,Fixture>?=null
 for(i in 0 until events.length()){
  val event=events.getJSONObject(i)
  val c=event.getJSONArray("competitions").getJSONObject(0)
  val status=c.getJSONObject("status").getJSONObject("type")
  val live=status.optString("state")=="in"
  val date=java.time.OffsetDateTime.parse(event.getString("date")).toInstant()
  if(!live && (status.optString("state")!="pre" || date<now.minusSeconds(3600)))continue
  if(date<now.minusSeconds(43200))continue
  val teams=c.getJSONArray("competitors")
  if(teams.length()!=2)continue
  fun name(n:Int)=teams.getJSONObject(n).getJSONObject("team").getString("shortDisplayName")
  fun points(n:Int)=teams.getJSONObject(n).optJSONObject("score")?.optString("displayValue").orEmpty()
  val score=if(live && points(0).isNotEmpty() && points(1).isNotEmpty())points(0)+" – "+points(1) else ""
  val time=if(live)status.optString("shortDetail","Live") else eastern.format(date)
  val network=c.optJSONArray("broadcasts")?.optJSONObject(0)?.optJSONObject("media")?.optString("shortName").orEmpty().ifBlank{"TV TBD"}
  val g=Game(listOf("","College","NBA","NFL")[category],name(0),name(1),badges[name(0)].orEmpty(),badges[name(1)].orEmpty(),score,time,network)
  val f=Fixture(event.getString("id"),category,g,live)
  if(live)return f
  if(next==null || date<next.first)next=date to f
 }
 return next?.second
}
fun fetchSchedule(index:Int):Fixture? {
 val url=URL("https://site.api.espn.com/apis/site/v2/sports/"+feeds[index]+"/schedule")
 val conn=url.openConnection() as HttpURLConnection
 return try {
  conn.connectTimeout=5000;conn.readTimeout=7000
  conn.setRequestProperty("Accept","application/json")
  val raw=conn.inputStream.bufferedReader().use{it.readText()}
  nextGame(raw,index,Instant.now())
 }finally{conn.disconnect()}
}
fun visible(schedule:Map<Int,Fixture>,profile:Int,league:Int):List<Fixture> =
 (0..3).filter { league!=0 || (profile!=1 || it<2) && (profile!=2 || it!=1) }
 .mapNotNull{schedule[it]}.filter{league==0 || it.category==league}.distinctBy{it.key}.sortedByDescending{it.live}
