package com.campuslift.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.campuslift.app.R
import com.campuslift.app.data.RideListItem
import com.campuslift.app.databinding.ItemRideBinding

/**
 * Available departures on the Available times screen. Tapping a card (or its Select button)
 * selects it; the selected card gets a red outline and its button reads "Selected".
 * ListAdapter compares old and new lists, so only cards that changed are redrawn.
 */
class RideAdapter(private val onSelect: (RideListItem) -> Unit) :
    ListAdapter<RideListItem, RideAdapter.Holder>(Diff) {

    private var busy = false
    private var selected: RideListItem? = null

    fun submit(rides: List<RideListItem>, booking: Boolean, selectedRide: RideListItem?) {
        if (busy != booking || selected != selectedRide) {
            busy = booking
            selected = selectedRide
            notifyItemRangeChanged(0, itemCount)   // only the selection and buttons change
        }
        submitList(rides)
    }

    class Holder(val binding: ItemRideBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemRideBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val ride = getItem(position)
        with(holder.binding) {
            val context = root.context
            val isSelected = ride == selected
            details.text = context.getString(R.string.ride_details, ride.driverName, ride.carModel,
                ride.pickup, ride.destination,
                context.departureText(ride.serviceDate, ride.departureTime), ride.seatsLeft)
            val canSelect = !busy && ride.seatsLeft > 0
            action.setText(if (isSelected) R.string.selected_ride else R.string.select_ride)
            action.isEnabled = canSelect
            action.setOnClickListener { onSelect(ride) }
            root.isClickable = canSelect
            root.setOnClickListener { if (canSelect) onSelect(ride) }
            root.isSelected = isSelected
            root.strokeColor = context.getColor(if (isSelected) R.color.campus_red else R.color.card_outline)
            root.strokeWidth = (context.resources.displayMetrics.density * if (isSelected) 2.5f else 1f).toInt()
        }
    }

    private object Diff : DiffUtil.ItemCallback<RideListItem>() {
        override fun areItemsTheSame(old: RideListItem, new: RideListItem) =
            old.rideId == new.rideId && old.serviceDate == new.serviceDate
        override fun areContentsTheSame(old: RideListItem, new: RideListItem) = old == new
    }
}
