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
}
