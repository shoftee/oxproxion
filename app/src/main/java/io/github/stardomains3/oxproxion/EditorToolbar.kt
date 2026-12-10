package io.github.stardomains3.oxproxion

import com.google.android.material.appbar.MaterialToolbar

/**
 * Full-screen editors show Save as a text button (menu item with
 * app:actionLayout="@layout/toolbar_save_button"). An action view does not go through the
 * toolbar's menu click listener, so route its clicks there.
 */
fun MaterialToolbar.routeTextAction(itemId: Int) {
    menu.findItem(itemId)?.actionView?.setOnClickListener { menu.performIdentifierAction(itemId, 0) }
}
