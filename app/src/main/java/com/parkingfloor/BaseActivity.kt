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
    private var onPermission: (() -> Unit)? = null

    protected fun show(layout: Int) {
        setContentView(layout)
        view(R.id.root).setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
    }

    protected fun view(id: Int): View = findViewById(id)
    protected fun click(id: Int, action: () -> Unit) = view(id).setOnClickListener { action() }
    protected fun text(id: Int, value: String) { findViewById<TextView>(id).text = value }
    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    protected fun askName(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            hint = "예: 집, 회사, 마트"
            setText(initial)
            setSelection(text.length)
        }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("저장") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) toast("이름을 입력해 주세요.") else onOk(name)
            }
            .setNegativeButton("취소", null).show()
    }

    /** 권한 확인 → 위치 측정 → 주소 변환 후, 고칠 수 있는 이름 입력창을 띄운다. */
    protected fun suggestPlace(title: String, fallback: String, onOk: (String, Spot) -> Unit) {
        if (!locator.permitted) {
            onPermission = { suggestPlace(title, fallback, onOk) }
            requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), 1)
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

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val next = onPermission ?: return
        onPermission = null
        if (locator.permitted) next()
        else toast("위치 권한이 없어 이름을 제안할 수 없습니다. 직접 입력해 주세요.")
    }

    override fun onDestroy() {
        locator.stop()
        super.onDestroy()
    }
}
