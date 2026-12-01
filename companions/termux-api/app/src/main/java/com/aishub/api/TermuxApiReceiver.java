package com.aishub.api;

/**
 * AiShub: the termux-api package's binary (rewritten for AiShub) sends to com.aishub.api/.TermuxApiReceiver, which
 * Android reads as this class name. This app's own Java package stays com.termux.api.
 */
public class TermuxApiReceiver extends com.termux.api.TermuxApiReceiver {
}
