package com.matinee.tv

data class Film(val image:Int,val title:String,val year:Int,val minutes:Int,val service:String,val lists:Int,val summary:String)
val profiles=listOf("Together","Profile A","Profile B")
val accounts=listOf("Household","First profile","Second profile")
val services=listOf("All services","HBO Max","Netflix","Prime Video")
val films=listOf(
 Film(0,"Dune: Part Two",2024,166,"HBO Max",3,"Paul must choose between the woman he loves and the fate of a desert world."),
 Film(1,"Past Lives",2023,106,"Netflix",3,"Two childhood friends reunite in New York after decades apart."),
 Film(2,"The Grand Budapest Hotel",2014,99,"Prime Video",1,"A concierge and a lobby boy become unlikely art thieves."),
 Film(3,"Interstellar",2014,169,"Netflix",3,"A pilot leaves his family to search for a new home for humanity."),
 Film(7,"Arrival",2016,116,"Prime Video",2,"A linguist races to understand twelve mysterious visitors."),
 Film(8,"La La Land",2016,128,"Netflix",1,"A pianist and an actress chase their dreams in Los Angeles."),
 Film(6,"Coco",2017,105,"HBO Max",2,"A musician follows a family mystery into the Land of the Dead."),
 Film(4,"Luther: The Fallen Sun",2023,129,"Netflix",3,"A detective escapes prison to finish an unsolved case.")
)
fun shortlist(profile:Int,filter:Int=0,provider:Int=0)=films.filter {
 (profile==0 || it.lists and profile !=0) && (filter!=1 || it.lists==3) &&
 (filter!=2 || it.minutes<120) && (provider==0 || it.service==services[provider])
}
data class Game(val league:String,val first:String,val second:String,val a:String,val b:String,val score:String,val time:String,val network:String)
