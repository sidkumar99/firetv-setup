package com.matinee.tv

import android.app.*
import android.os.Bundle
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.*
import android.widget.*

class MainActivity: Activity(){
 private val profiles by lazy { runCatching { assets.open("household.txt").bufferedReader().use {it.readLines().take(3)} }.getOrNull()?.takeIf{it.size==3} ?: com.matinee.tv.profiles }
 private val accounts by lazy { runCatching { assets.open("household.txt").bufferedReader().use {it.readLines().drop(3)} }.getOrNull()?.takeIf{it.size==3} ?: com.matinee.tv.accounts }
 private val imported by lazy {
  runCatching {
   val snapshot=java.io.File(filesDir,"lists.json")
   val rows=org.json.JSONArray(if(snapshot.exists()) snapshot.readText() else assets.open("lists.json").bufferedReader().use{it.readText()})
   (0 until rows.length()).map { i->
    val row=rows.getJSONObject(i)
    val title=row.getString("title")
    val year=row.getInt("year")
    val flags=row.getInt("lists")
    val known=films.find{it.title.equals(title,true)&&it.year==year}
    Film(known?.image ?: -1,title,year,known?.minutes ?: 0,"",flags,known?.summary ?: "Imported from Letterboxd")
   }
  }.getOrNull().orEmpty()
 }
 private var query=""
 private var offset=0
 private val fixtures=mutableMapOf<Int,Fixture>()
 private var note="Loading schedules…"
 private var refreshing=false
 private val timer=android.os.Handler(android.os.Looper.getMainLooper())
 private val refresh=object:Runnable{ override fun run(){
  if(!refreshing && (page==1 || page==3))loadGames()
  timer.postDelayed(this,60000)
 }}
 override fun onResume(){super.onResume();timer.postDelayed(refresh,60000)}
 override fun onPause(){timer.removeCallbacks(refresh);super.onPause()}
 private fun loadGames(){
  if(refreshing)return
  refreshing=true
  Thread {
   val result=mutableMapOf<Int,Fixture>()
   var missing=0
   for(i in 0..3)try{fetchSchedule(i)?.let{result[i]=it}}catch(e:Exception){missing++}
   runOnUiThread{
    if(!isDestroyed && !isFinishing){
     refreshing=false;fixtures.clear();fixtures.putAll(result)
     note=when(missing){4->"Schedule unavailable · Retry";0->"ESPN · ET · "+java.time.LocalTime.now(java.time.ZoneId.of("America/New_York")).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));else->"Partial schedule · Retry"}
     if(::stage.isInitialized && (page==1||page==3)){
      val focus=stage.indexOfChild(currentFocus)
      render();stage.getChildAt(focus)?.takeIf{it.isFocusable}?.requestFocus()
     }
    }
   }
  }.start()
 }
 private val prefs by lazy { getSharedPreferences("household",0) }
 private val regular by lazy { Typeface.createFromAsset(assets,"regular.ttf") }
 private val bold by lazy { Typeface.createFromAsset(assets,"bold.ttf") }
 private val logo by lazy { Typeface.createFromAsset(assets,"brand.ttf") }
 private val bitmaps=mutableMapOf<String,Bitmap>()
 private lateinit var stage:FrameLayout
 private var scale=1f
 private var page=0
 private var who=0
 private var mode=0
 private var provider=0
 private var league=0
 private var hide=false
 private val white="#FFF8EF"
 private val gold="#EBC899"
 private val grey="#D5D1CE"
 private val serif=Typeface.SERIF
 private fun px(i:Int)=(i*scale+.5f).toInt()
 private fun color(s:String)=Color.parseColor(s)
 private fun box(fill:String,focus:Boolean=false)=GradientDrawable().apply{
  setColor(color(fill)); cornerRadius=px(12).toFloat()
  if(focus)setStroke(px(3),Color.WHITE)
 }
 override fun onCreate(b:Bundle?){
  super.onCreate(b)
  who=prefs.getInt("profile",0);hide=prefs.getBoolean("hide",false)
  val root=FrameLayout(this)
  root.setBackgroundColor(Color.BLACK)
  setContentView(root)
  root.post{
   scale=minOf(root.width/1280f,root.height/720f)
   stage=FrameLayout(this)
   root.addView(stage,FrameLayout.LayoutParams(px(1280),px(720),Gravity.CENTER))
   render()
  }
 }
 private fun <T:View> add(v:T,x:Int,y:Int,w:Int,h:Int):T {
  stage.addView(v,FrameLayout.LayoutParams(px(w),px(h)).apply{leftMargin=px(x);topMargin=px(y)})
  return v
 }
 private fun label(s:String,x:Int,y:Int,w:Int,h:Int,size:Int=17,ink:String=white,font:Typeface=regular)=
  add(TextView(this),x,y,w,h).apply{
   text=s;setTextColor(color(ink));typeface=font
   setTextSize(TypedValue.COMPLEX_UNIT_PX,size*scale)
   gravity=Gravity.CENTER_VERTICAL;includeFontPadding=false
  }
 private fun image(id:String,x:Int,y:Int,w:Int,h:Int)=add(ImageView(this),x,y,w,h).apply{
  scaleType=ImageView.ScaleType.CENTER_CROP
  if(id.isNotEmpty())try{
   setImageBitmap(bitmaps.getOrPut(id){ assets.open(id+".img").use{BitmapFactory.decodeStream(it)} })
  }catch(_:java.io.IOException){}
 }
 private fun key(v:View,fill:String,action:()->Unit){
  v.isFocusable=true; v.isFocusableInTouchMode=true
  v.background=box(fill)
  v.setOnClickListener{action()}
  v.setOnFocusChangeListener{item,focused->
   item.background=box(if(focused)"#584436" else fill,focused)
   item.translationZ=if(focused && item is TextView) 5f else 0f
   val m=if(focused)1.035f else 1f
   item.animate().scaleX(m).scaleY(m).setDuration(120).start()
  }
 }
 private fun button(s:String,x:Int,y:Int,w:Int,selected:Boolean=false,action:()->Unit):TextView{
  val v=label(s,x,y,w,48,16,if(selected)gold else white,bold)
  v.gravity=Gravity.CENTER
  key(v,if(selected)"#40342D" else "#CC292829",action)
  return v
 }
 private fun navigate(n:Int){ page=n;offset=0;query="";render();if(n==1||n==3)loadGames() }
 private fun render(){
  stage.removeAllViews();stage.setBackgroundColor(color("#101012"))
  if(page<2){
   if(page==1)image("sport3",310,0,970,546) else {
    val bg=add(View(this),0,0,1280,548)
    bg.background=GradientDrawable(GradientDrawable.Orientation.TR_BL,intArrayOf(color("#DE7147"),color("#603048"),color("#161320")))
    val mark=label(if(feature()?.title=="Magnolia")"M" else "P",650,-97,590,636,490,"#47FFD69F",logo)
    mark.gravity=Gravity.CENTER
   }
   add(View(this),300,0,980,549).background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(color("#101012"),0,0))
   add(View(this),0,0,1280,548).background=GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,intArrayOf(color("#101012"),0,color("#70000000")))
  }
  label("Matinée.",60,24,210,61,37,white,logo)
  listOf("Home","Cinema","Sports","Spotify").forEachIndexed{i,s->
   val dest=listOf(0,2,3,4)[i]
   button(s,266+i*138,32,if(i==3)182 else 126,dest==page || i==0&&page==1){if(i==3)launch("Spotify") else navigate(dest)}
  }
  add(TextClock(this),890,30,138,50).apply{
   setTextColor(color(grey));format12Hour="h:mm a";format24Hour="HH:mm"
   gravity=Gravity.CENTER;setTextSize(TypedValue.COMPLEX_UNIT_PX,17*scale)
  }
  button(profiles[who]+"  ▾",1040,32,176){profileMenu()}
  when(page){0,1->home();2->cinema();3->sports()}
  label("MATINÉE    /    PREVIEW      •      Private Letterboxd snapshot   /   Service shortcuts open apps",62,670,1100,30,14,"#ABA7A5")
 }
 private fun profileMenu(){
  AlertDialog.Builder(this).setTitle("Who’s watching?").setItems(profiles.mapIndexed{i,n->n+"    "+accounts[i]}.toTypedArray()){_,i->
   who=i;offset=0;query="";mode=0;provider=0;league=0;prefs.edit().putInt("profile",who).apply();render()
  }.show()
 }
 private fun feature():Film? {
  val mutual=imported.filter{it.lists==3}
  return if(mutual.isEmpty())imported.firstOrNull() else mutual[(System.currentTimeMillis()/86400000 % mutual.size).toInt()]
 }
 private fun home(){
  if(page==0){
   val lead=feature()?:films.first()
   label(if(lead.lists==3)"ON BOTH WATCHLISTS" else "FROM THE HOUSEHOLD",64,123,510,30,15,gold,bold)
   label(lead.title,60,155,750,81,if(lead.title.length>21)35 else 61,white,serif)
   label(lead.year.toString()+"    ·    Letterboxd",64,240,460,31,18)
   label(if(lead.lists==3)"You and Sid saved this one. A good place to start tonight." else "From your saved films.",64,279,445,64,18,grey)
   button("Film details",64,356,210,true){detail(lead)}.requestFocus()
   button(if(who==0)"Pick for us" else "Pick for me",290,356,159){pick(lead)}
   button("Illinois game day  ›",992,356,224){navigate(1)}
   label(if(imported.isEmpty())"Sample watchlists" else if(who==0)"From your watchlists" else profiles[who]+"’s watchlist",64,423,660,46,29,white,serif)
   button("Cinema  ›",1066,420,150){navigate(2)}
   posters(if(imported.isEmpty())shortlist(who).drop(1)+films.first() else shelf(),482,116,174)
  }else{
   val game=fixtures[0]?.game
   label("ILLINOIS BASKETBALL    /    "+note,64,125,670,30,15,gold,bold)
   label(if(game!=null)game.first+" vs. "+game.second else "Illinois",60,157,650,80,38,white,serif)
   image("ill",64,238,54,54)
   label(if(hide)"" else game?.score.orEmpty(),133,240,220,50,28,white,bold)
   label(game?.let{it.time+"    /    "+it.network} ?: if(refreshing)"Checking schedule…" else "No current matchup",64,296,530,46,18,grey)
   button("▶   Open YouTube TV",64,356,237,true){launch("YouTube TV")}.requestFocus()
   button("All games",317,356,150){navigate(3)}
   button("Movie night  ›",992,356,224){navigate(0)}
   label("Around the leagues",64,418,660,47,29,white,serif)
   cards(visible(fixtures,who,0).take(3).map{it.game},477)
  }
 }
 private fun shelf():List<Film>{
  val pool=collection()
  if(who!=0)return pool.take(8)
  val shared=pool.filter{it.lists==3}
  val a=pool.filter{it.lists==1}
  val b=pool.filter{it.lists==2}
  return (shared+(0..7).flatMap{listOfNotNull(a.getOrNull(it),b.getOrNull(it))}).take(8)
 }
 private fun posters(items:List<Film>,y:Int,w:Int,h:Int){
  items.forEachIndexed{i,m->
   val x=64+i*146
   val poster:View=if(m.image<0 || !assets.list("").orEmpty().contains(m.image.toString()+".img"))
    label(m.title+"\n\n"+m.year,x,y,w,h,if(m.title.length>24)14 else 17,white,serif).apply{
     gravity=Gravity.CENTER;setAutoSizeTextTypeUniformWithConfiguration(px(10),px(19),1,TypedValue.COMPLEX_UNIT_PX)
    }
    else image(m.image.toString(),x,y,w,h)
   poster.contentDescription=m.title;poster.setPadding(px(5),px(5),px(5),px(5))
   val palette=listOf("#663941","#1E4551","#52422B","#343657","#583628","#284437","#48324D")
   key(poster,if(poster is TextView)palette[(m.title.hashCode() and Int.MAX_VALUE)%palette.size] else "#00000000"){detail(m)}
   if(page==2)label(if(m.service.isEmpty())listOf("",profiles[1],profiles[2],"Both lists")[m.lists] else m.service,x,y+h+5,139,34,15,grey)
  }
 }
 private fun collection()=imported.filter{(who==0 || it.lists and who!=0) && (page!=2 || mode==0 || mode==1 && it.lists==3 || mode==2 && it.title.contains(query,true))}
 private fun cinema(){
  label((if(imported.isEmpty())"SAMPLE    /    " else "LETTERBOXD    /    ")+accounts[who],64,128,900,37,17,gold,bold)
  label(if(who==0)"Our watchlists" else profiles[who]+"’s watchlist",60,171,930,78,52,white,serif)
  listOf("All films","Both lists",if(imported.isEmpty())"Under 2 hours" else "Search").forEachIndexed{i,s->
   val v=button(s,64+i*191,276,178,mode==i){
    if(i==2 && imported.isNotEmpty()){
     val field=EditText(this);field.setText(query);field.hint="Film title"
     AlertDialog.Builder(this).setTitle("Search watchlist").setView(field).setPositiveButton("Search"){_,_->
      query=field.text.toString().trim();mode=2;offset=0;render()
     }.setNegativeButton("Cancel",null).show()
    }else{mode=i;offset=0;render()}
   }
   if(mode==i)v.requestFocus()
  }
  if(imported.isEmpty())button(services[provider]+"  ▾",637,276,195){
   AlertDialog.Builder(this).setTitle("Streaming service").setItems(services.toTypedArray()){_,i->provider=i;render()}.show()
  }
  button(if(who==0)"Pick for us" else "Pick for me",850,276,170){pick(null)}
  val items=if(imported.isEmpty())shortlist(who,mode,provider) else collection()
  if(imported.isNotEmpty())label(items.size.toString()+" films   ·   "+(if(items.isEmpty())"0" else (offset/8+1).toString())+"/"+((items.size+7)/8),650,276,180,48,19,gold)
  if(offset>0)button("‹ Prev",1030,276,86){offset-=8;render()}
  if(offset+8<items.size)button("Next ›",1127,276,86){offset+=8;render()}
  if(items.isEmpty())label("No matches. Try another film title.",64,378,920,62,24)
  posters(items.drop(offset).take(8),372,130,195)
 }
 private fun pick(skip:Film?){
  val pool=if(imported.isNotEmpty())collection() else if(page==2)shortlist(who,mode,provider) else shortlist(who)
  val remaining=pool.filter{it!=skip}
  val choices=if(who==0 && remaining.isNotEmpty()){
   val group=remaining.map{it.lists}.distinct().random()
   remaining.filter{it.lists==group}
  }else remaining
  val m=choices.randomOrNull()
  if(m==null)toast("No other matches. Try another list.") else detail(m)
 }
 private fun detail(m:Film){
  val owner=listOf("",profiles[1],profiles[2],"Both lists")[m.lists]
  if(m.service.isEmpty()){
   val options=arrayOf("Another pick","Open Netflix","Open HBO Max","Open Prime Video")
   AlertDialog.Builder(this).setTitle(m.title+" · "+m.year+" · "+owner).setItems(options){_,i->if(i==0)pick(m) else launch(options[i].removePrefix("Open "))}.setNegativeButton("Back",null).show()
   return
  }
  AlertDialog.Builder(this).setTitle(m.title).setMessage("$owner   ·   ${m.year}   ·   ${m.minutes} min\n\n${m.summary}\n\nSample availability. Opens the service home screen.")
   .setPositiveButton("Open "+m.service){_,_->launch(m.service)}
   .setNeutralButton("Another pick"){_,_->pick(m)}.setNegativeButton("Back",null).show()
 }
 private fun sports(){
  label("SPORTS    /    "+profiles[who],64,126,600,40,16,gold,bold)
  label("Game night",60,164,660,74,53,white,serif)
  label(listOf("Illinois   ·   Knicks   ·   Bulls   ·   Bears","Illinois   ·   Knicks","Illinois   ·   Bulls   ·   Bears")[who],64,249,930,40,21,grey)
  listOf("My games","College","NBA","NFL").forEachIndexed{i,s->
   val v=button(s,64+i*163,312,150,league==i){league=i;offset=0;render()}
   if(league==i)v.requestFocus()
  }
  button(if(hide)"Show scores" else "Hide scores",727,312,190){hide=!hide;prefs.edit().putBoolean("hide",hide).apply();render()}
  button("Illinois game day  ›",980,312,236){navigate(1)}
  label("Live & upcoming    /    "+note,64,395,940,55,24,white,serif)
  button(if(refreshing)"Refreshing…" else "Refresh",1010,397,205){loadGames()}
  val rows=visible(fixtures,who,league)
  if(rows.size>3)button(if(offset==0)"More ›" else "‹ Back",868,397,130){offset=if(offset==0)3 else 0;render()}
  if(rows.size<=3)offset=0
  cards(rows.drop(offset).take(3).map{it.game},465)
 }
 private fun cards(items:List<Game>,y:Int){
  if(items.isEmpty())label(if(refreshing)"Loading games…" else "No game available · "+note,64,y,1100,76,21,grey)
  items.forEachIndexed{i,g->
   val x=64+i*388
   val v=add(View(this),x,y,370,179)
   v.contentDescription=g.first+" vs "+g.second+" on "+g.network
   key(v,listOf("#372521","#202D40","#253037")[i]){
    AlertDialog.Builder(this).setTitle(g.first+" vs. "+g.second).setMessage("Schedule listing · "+g.network+"\nOpens YouTube TV without selecting a channel.").setPositiveButton("Open YouTube TV"){_,_->launch("YouTube TV")}.setNegativeButton("Back",null).show()
   }
   label(g.league,x+18,y+9,105,28,15,gold,bold)
   label(g.time,x+133,y+9,228,28,15,grey)
   listOf(g.first,g.second).forEachIndexed{j,name->
    val yy=y+41+j*44
    image(if(j==0)g.a else g.b,x+17,yy,39,39)
    label(name,x+70,yy,203,39,21,white,bold)
    if(!hide&&g.score.isNotEmpty())label(g.score.split(" – ")[j],x+293,yy,64,39,22,white,bold)
   }
   label(g.network+"    ·    Open YouTube TV",x+19,y+133,320,34,15,grey)
  }
 }
 private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
 private fun launch(name:String){
  val ids=when(name){
   "Netflix"->listOf("com.netflix.ninja","com.netflix.mediaclient")
   "HBO Max"->listOf("com.wbd.stream","com.hbo.hbonow","com.hbo.hbomax")
   "Prime Video"->listOf("com.amazon.amazonvideo.livingroom","com.amazon.avod.thirdpartyclient","com.amazon.avod")
   "YouTube TV"->listOf("com.google.android.youtube.tvunplugged","com.amazon.firetv.youtube.tvunplugged")
   "Spotify"->listOf("com.spotify.tv.android","com.spotify.music")
   else->return
  }
  for(id in ids)try{
   val intent=packageManager.getLeanbackLaunchIntentForPackage(id)?:packageManager.getLaunchIntentForPackage(id)?:continue
   startActivity(intent);return
  }catch(_:android.content.ActivityNotFoundException){}catch(_:SecurityException){}
  toast("No accessible "+name+" shortcut found on this device.")
 }
 @Deprecated("Fire TV Back key")
 override fun onBackPressed(){if(page!=0)navigate(0) else finish()}
}
