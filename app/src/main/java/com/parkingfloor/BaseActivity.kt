package com.parkingfloor

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

abstract class BaseActivity : Activity() {
    protected val locator by lazy { Locator(this) }
    private var onPermission: ((Boolean) -> Unit)? = null

    protected fun show(layout: Int) {
        window.setDecorFitsSystemWindows(false)
        setContentView(layout)
        val header = view(R.id.header)
        val top = header.paddingTop
        view(R.id.root).setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, 0, b.right, b.bottom)
            header.setPadding(header.paddingLeft, top + b.top, header.paddingRight, header.paddingBottom)
            insets
        }
    }

    protected fun view(id: Int): View = findViewById(id)
    protected fun click(id: Int, action: () -> Unit) = view(id).setOnClickListener { action() }
    /** 센서 신호마다 불리므로 내용이 바뀔 때만 화면을 갱신한다. */
    protected fun text(id: Int, value: String) {
        val v = findViewById<TextView>(id)
        if (v.text.toString() != value) v.text = value
    }
    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    protected fun askName(title: String, initial: String, hint: String = "예: 집, 회사, 마트", onOk: (String) -> Unit) =
        ask(title, initial, hint) { name ->
            if (name.isEmpty()) toast("이름을 입력해 주세요.") else onOk(name)
        }

    protected fun ask(title: String, initial: String, hintText: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            hint = hintText
            setText(initial)
            setSelection(text.length)
        }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("저장") { _, _ -> onOk(input.text.toString().trim()) }
            .setNegativeButton("취소", null).show()
    }

    protected fun askLocation(onResult: (Boolean) -> Unit) {
        onPermission = onResult
        requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), 1)
    }

    /** 권한 확인 → 위치 측정 → 주소 변환 후, 고칠 수 있는 이름 입력창을 띄운다. */
    protected fun suggestPlace(title: String, fallback: String, onOk: (String, Spot) -> Unit) {
        if (!locator.permitted) {
            askLocation { granted ->
                if (granted) suggestPlace(title, fallback, onOk)
                else toast("위치 권한이 없어 이름을 제안할 수 없습니다. 직접 입력해 주세요.")
            }
            return
        }
        toast("현재 위치를 찾는 중…")
        locator.locate { spot ->
            if (spot == null) {
                toast("위치를 찾지 못했습니다. 위치 기능을 켜고 지상에서 다시 시도해 주세요.")
                return@locate
            }
            locator.nameOf(spot) { name ->
                if (isFinishing || isDestroyed) return@nameOf
                if (name == null) toast("주소를 찾지 못했습니다. 이름을 직접 입력해 주세요.")
                askName(title, name ?: fallback) { onOk(it, spot) }
            }
        }
    }

    /** 주소·건물명이나 지도에서 복사한 좌표로 위치를 찾아, 고칠 수 있는 이름 입력창을 띄운다. */
    protected fun searchPlace(title: String, onOk: (String, Spot) -> Unit) {
        ask("주소로 찾기", "", "주소, 건물명 또는 좌표") { query ->
            if (query.isEmpty()) return@ask toast("주소를 입력해 주세요.")
            toast("찾는 중…")
            val spot = Geo.parseSpot(query)
            if (spot != null) {
                locator.nameOf(spot) { name ->
                    if (isFinishing || isDestroyed) return@nameOf
                    if (name == null) toast("주소를 찾지 못했습니다. 이름을 직접 입력해 주세요.")
                    askName(title, name.orEmpty()) { onOk(it, spot) }
                }
            } else locator.search(query) { found ->
                if (isFinishing || isDestroyed) return@search
                when {
                    found == null -> toast("주소 검색에 연결하지 못했습니다. 인터넷 연결을 확인해 주세요.")
                    found.isEmpty() -> toast("찾지 못했습니다. 도로명 주소나 지도에서 복사한 좌표로 다시 시도해 주세요.")
                    else -> AlertDialog.Builder(this).setTitle("위치 선택")
                        .setItems(found.map { it.address }.toTypedArray()) { _, i ->
                            askName(title, found[i].name) { onOk(it, found[i].spot) }
                        }
                        .setNegativeButton("취소", null).show()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val next = onPermission ?: return
        onPermission = null
        next(locator.permitted)
    }

    override fun onDestroy() {
        locator.stop()
        super.onDestroy()
    }
}
