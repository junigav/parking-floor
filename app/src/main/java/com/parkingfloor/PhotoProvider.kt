package com.parkingfloor

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** 주차 사진 한 장. 앱 내부에만 저장되어 갤러리에는 나타나지 않는다. */
object Photo {
    val captureUri: Uri = Uri.parse("content://com.parkingfloor.photo/capture.jpg")

    fun file(c: Context) = File(c.filesDir, "car.jpg")

    /** 촬영을 취소해도 이전 사진이 남도록 임시 파일에 먼저 받는다. */
    fun temp(c: Context) = File(c.filesDir, "capture.jpg")
}

class PhotoProvider : ContentProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(Photo.temp(context!!), ParcelFileDescriptor.parseMode(mode))

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
}
