package com.ourmusic.foundation

data class TimedWord(val timeMs:Long,val text:String)
data class TimedLine(val timeMs:Long,val text:String,val words:List<TimedWord>)

object TimedLyrics {
    private val lineTag=Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val wordTag=Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val offsetTag=Regex("\\[offset:([+-]?\\d+)]",RegexOption.IGNORE_CASE)
    private fun timestamp(m:MatchResult):Long {
        val f=m.groupValues[3].padEnd(3,'0').take(3).toLongOrNull() ?: 0
        return (m.groupValues[1].toLong()*60+m.groupValues[2].toLong())*1000+f
    }
    fun parse(raw:String):List<TimedLine> {
        val offset=offsetTag.find(raw)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-60000,60000) ?: 0
        return raw.lineSequence().flatMap { line ->
            val starts=lineTag.findAll(line).takeWhile { it.range.first==0 || line[it.range.first-1]==']' }.toList()
            if(starts.isEmpty())return@flatMap emptySequence()
            val body=line.substring(starts.last().range.last+1)
            val wordMatches=wordTag.findAll(body).toList()
            val first=timestamp(starts.first())
            starts.asSequence().map { start ->
                val begin=timestamp(start)
                val words=wordMatches.mapIndexed { i,m ->
                    val to=wordMatches.getOrNull(i+1)?.range?.first ?: body.length
                    TimedWord((timestamp(m)+begin-first+offset).coerceAtLeast(0),body.substring(m.range.last+1,to))
                }
                TimedLine((begin+offset).coerceAtLeast(0),body.replace(wordTag,"").trim(),words)
            }
        }.filter{it.text.isNotBlank()}.sortedBy{it.timeMs}.toList()
    }
    fun active(lines:List<TimedLine>,positionMs:Long):Int {
        var low=0;var high=lines.size-1;var found=-1
        while(low<=high){val mid=(low+high)/2;if(lines[mid].timeMs<=positionMs){found=mid;low=mid+1}else high=mid-1}
        return found
    }
}
