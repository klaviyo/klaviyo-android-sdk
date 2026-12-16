package com.klaviyo.sample

object SampleTestTags {
    // Profile section
    const val FIELD_EXTERNAL_ID = "field_external_id"
    const val FIELD_EMAIL = "field_email"
    const val FIELD_PHONE = "field_phone_number"
    const val BTN_SET_EXTERNAL_ID = "btn_set_external_id"
    const val BTN_SET_EMAIL = "btn_set_email"
    const val BTN_SET_PHONE = "btn_set_phone_number"
    const val BTN_SET_PROFILE = "btn_set_profile"
    const val BTN_RESET_PROFILE = "btn_reset_profile"

    // Subscription section
    const val TOGGLE_SUBSCRIBE_MARKETING = "toggle_subscribe_marketing"

    // Events section
    const val BTN_CREATE_TEST_EVENT = "btn_create_test_event"
    const val BTN_VIEWED_PRODUCT = "btn_viewed_product"

    // Forms section
    const val TOGGLE_FORMS_PREVIEW = "toggle_forms_preview"
    const val FIELD_FORMS_PREVIEW_TOKEN = "field_forms_preview_token"
    const val BTN_SET_FORMS_PREVIEW_TOKEN = "btn_set_forms_preview_token"
    const val BTN_REGISTER_FORMS = "btn_register_forms"
    const val BTN_UNREGISTER_FORMS = "btn_unregister_forms"

    // Push section
    const val BTN_REQUEST_NOTIFICATION_PERMISSION = "btn_request_notification_permission"
    const val TEXT_NOTIFICATION_PERMISSION_GRANTED = "text_notification_permission_granted"
    const val TEXT_PUSH_TOKEN = "text_push_token"
}

object LocationTestTags {
    const val BTN_REGISTER_GEOFENCING = "btn_register_geofencing"
    const val BTN_UNREGISTER_GEOFENCING = "btn_unregister_geofencing"
    const val BTN_REQUEST_LOCATION_PERMISSION = "btn_request_location_permission"
    const val BTN_REQUEST_BACKGROUND_LOCATION_PERMISSION = "btn_request_background_location_permission"
    const val TEXT_BACKGROUND_LOCATION_GRANTED = "text_background_location_granted"
    const val BTN_TOGGLE_MAP_EXPAND = "btn_toggle_map_expand"
    const val BTN_REFRESH_GEOFENCES = "btn_refresh_geofences"
}

/**
 * Names match the Android test app and React Native example app, so one automation pass can
 * target all of them.
 */
object InboxTestTags {
    const val BTN_OPEN = "inbox_home_entry_button"
    const val SCREEN = "inbox_screen"
    const val UNREAD_BADGE = "inbox_unread_badge"
    const val SUMMARY = "inbox_pages_result"
    const val CHANGE_SIGNAL_COUNT = "inbox_change_signal_count_text"
    const val STATE_NOTICE = "inbox_state_notice"
    const val ERROR = "inbox_error_label"
    const val EMPTY = "inbox_empty_label"
    const val PAGE_SIZE_VALUE = "inbox_page_size_value"
    const val PAGE_SIZE_DECREASE = "inbox_page_size_decrease_button"
    const val PAGE_SIZE_INCREASE = "inbox_page_size_increase_button"
    const val BTN_ARCHIVE_ALL = "inbox_archive_all_button"
    const val BTN_MARK_ALL_READ = "inbox_mark_all_read_button"
    const val BTN_UNARCHIVE_ALL = "inbox_unarchive_all_button"
    const val BTN_CLEAR_ALL = "inbox_clear_all_button"
    const val BTN_LOAD_MORE = "inbox_load_more_button"
    const val BTN_DEVELOPER = "inbox_developer_button"
    const val MORE_MENU = "inbox_more_menu"
    const val DETAIL = "inbox_detail_screen"
    const val BTN_BACK = "inbox_back_button"
    const val BTN_DETAIL_ARCHIVE = "inbox_detail_archive_button"
    const val TYPES_VALUE = "inbox_types_value"
    const val TYPES_ALL = "inbox_types_all_button"
    const val TYPES_PUSH = "inbox_types_push_button"
    const val TYPES_UNKNOWN = "inbox_types_unknown_button"
    const val DETAIL_FACTS = "inbox_detail_facts"
    const val ROW_THUMBNAIL = "inbox_row_thumbnail"

    fun mailbox(name: String) = "inbox_mailbox_$name"
    fun action(id: String) = "inbox_action_$id"
    fun message(id: String) = "inbox_message_$id"
    fun readToggle(id: String) = "inbox_read_toggle_$id"
    fun archiveToggle(id: String) = "inbox_archive_toggle_$id"
}
