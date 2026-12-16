package com.winx.tools.vault.controller;

import com.winx.tools.vault.VaultSession;

/** What the screens of «Сейф» need from the place that shows them. */
public interface VaultHost {

    VaultSession session();

    /** The password was right or the account was just made: show the records. */
    void opened();
}
