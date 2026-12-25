package com.caratiempo.app

internal object UpdateRules {
    fun version(value:String):List<Int>? {
        val match=Regex("v?(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})").matchEntire(value)?:return null
        return match.groupValues.drop(1).map{it.toInt()}
    }
    fun newer(candidate:String,installed:String):Boolean {
        val a=version(candidate)?:return false
        val b=version(installed)?:return false
        for(i in a.indices)if(a[i]!=b[i])return a[i]>b[i]
        return false
    }
    fun expectedUrl(tag:String):String? {
        if(!tag.startsWith("v")||version(tag)==null)return null
        return "https://github.com/dioniciogarcia/CaraTiempo/releases/download/$tag/CaraTiempo-$tag.apk"
    }
    fun validDigest(digest:String):Boolean=Regex("[a-f0-9]{64}").matches(digest)
    fun allowArchive(installedPackage:String,archivePackage:String,installedCode:Long,archiveCode:Long,installedSigners:Set<String>,archiveSigners:Set<String>):Boolean =
        installedPackage==archivePackage&&archiveCode>installedCode&&installedSigners.isNotEmpty()&&installedSigners==archiveSigners
    fun megabytes(bytes:Long)="${(bytes+500_000)/1_000_000} MB"
    fun timeLeft(remaining:Long,perSecond:Long):String {
        if(perSecond<=0)return ""
        val s=remaining/perSecond
        return when{s<5->"a few seconds left";s<55->"about ${(s+4)/5*5} seconds left";s<90->"about a minute left";else->"about ${(s+30)/60} minutes left"}
    }
    /** RELEASE_NOTES.md starts with "# 1.2.3"; notes for any other version are ignored. */
    fun notes(text:String,tag:String):List<String> {
        val lines=text.lines().map{it.trim()}
        if(lines.firstOrNull{it.isNotEmpty()}!="# "+tag.removePrefix("v"))return emptyList()
        return lines.filter{it.startsWith("- ")}.map{it.drop(2).trim().take(160)}.filter{it.isNotEmpty()}.take(8)
    }
}
