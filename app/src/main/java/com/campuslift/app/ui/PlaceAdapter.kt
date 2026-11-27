package com.campuslift.app.ui

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Filter
import com.campuslift.app.routing.Place

/**
 * Suggestions under the destination search bar. The places already come filtered from the
 * search, so the adapter's own text filter is switched off (it would hide good matches).
 */
class PlaceAdapter(context: Context) :
    ArrayAdapter<Place>(context, android.R.layout.simple_dropdown_item_1line, ArrayList()) {

    fun update(places: List<Place>) {
        setNotifyOnChange(false)
        clear()
        addAll(places)
        notifyDataSetChanged()
    }

    private val passThrough = object : Filter() {
        // The count tells AutoCompleteTextView whether to keep the list open.
        override fun performFiltering(constraint: CharSequence?) = FilterResults().apply { count = this@PlaceAdapter.count }
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) = notifyDataSetChanged()
    }

    override fun getFilter(): Filter = passThrough
}
