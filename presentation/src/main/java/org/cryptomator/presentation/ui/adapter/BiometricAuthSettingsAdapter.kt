package org.cryptomator.presentation.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import androidx.core.view.ViewCompat
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ItemBiometricAuthVaultBinding
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.model.comparator.VaultPositionComparator
import org.cryptomator.presentation.ui.adapter.BiometricAuthSettingsAdapter.BiometricAuthSettingsViewHolder
import javax.inject.Inject

class BiometricAuthSettingsAdapter //
@Inject
constructor() : RecyclerViewBaseAdapter<VaultModel, BiometricAuthSettingsAdapter.OnVaultBiometricAuthSettingsChanged, BiometricAuthSettingsViewHolder, ItemBiometricAuthVaultBinding>(VaultPositionComparator()) {

	private var onVaultBiometricAuthSettingsChanged: OnVaultBiometricAuthSettingsChanged? = null
	private var waitingVaultId: Long? = null

	interface OnVaultBiometricAuthSettingsChanged {

		fun onVaultBiometricAuthSettingsChanged(vaultModel: VaultModel, useBiometricAuth: Boolean)
	}

	fun addOrUpdate(vault: VaultModel?) {
		if (contains(vault)) {
			replaceItem(vault)
		} else {
			addItem(vault)
		}
	}

	fun showUnlockWait(vaultId: Long?) {
		if (waitingVaultId == vaultId) {
			return
		}
		val previous = waitingVaultId
		waitingVaultId = vaultId
		previous?.let { notifyVaultChanged(it) }
		vaultId?.let { notifyVaultChanged(it) }
	}

	/** A list cleared by the general switch stays empty. */
	fun replaceIfShown(vault: VaultModel) {
		if (contains(vault)) {
			replaceItem(vault)
		}
	}

	/** Binds the whole row again, its switch from the stored state. */
	fun rebind(vaultId: Long) {
		val position = itemCollection.indexOfFirst { it.vaultId == vaultId }
		if (position >= 0) {
			notifyItemChanged(position)
		}
	}

	private fun notifyVaultChanged(vaultId: Long) {
		val position = itemCollection.indexOfFirst { it.vaultId == vaultId }
		if (position >= 0) {
			notifyItemChanged(position, UNLOCK_WAIT_CHANGED)
		}
	}

	override fun onBindViewHolder(holder: BiometricAuthSettingsViewHolder, position: Int, payloads: MutableList<Any>) {
		// a full bind would reset the switch from the saved password while the user's switch-on is being verified
		if (payloads.isNotEmpty() && payloads.all { it == UNLOCK_WAIT_CHANGED }) {
			holder.bindUnlockWait(getItem(position))
		} else {
			super.onBindViewHolder(holder, position, payloads)
		}
	}

	override fun getItemBinding(inflater: LayoutInflater, parent: ViewGroup?, viewType: Int): ItemBiometricAuthVaultBinding {
		return ItemBiometricAuthVaultBinding.inflate(inflater, parent, false)
	}

	override fun createViewHolder(binding: ItemBiometricAuthVaultBinding, viewType: Int): BiometricAuthSettingsViewHolder {
		return BiometricAuthSettingsViewHolder(binding)
	}

	fun setOnItemClickListener(onVaultBiometricAuthSettingsChanged: OnVaultBiometricAuthSettingsChanged) {
		this.onVaultBiometricAuthSettingsChanged = onVaultBiometricAuthSettingsChanged
	}

	inner class BiometricAuthSettingsViewHolder(private val binding: ItemBiometricAuthVaultBinding) : RecyclerViewBaseAdapter<VaultModel, BiometricAuthSettingsAdapter.OnVaultBiometricAuthSettingsChanged, BiometricAuthSettingsViewHolder, ItemBiometricAuthVaultBinding>.ItemViewHolder(binding.root) {

		override fun bind(position: Int) {
			val vaultModel = getItem(position)

			binding.vaultName.text = vaultModel.name
			binding.cloud.setImageResource(vaultModel.cloudImageResource)
			val waiting = bindUnlockWait(vaultModel)

			// a waiting vault is being switched on and has no saved password yet
			binding.toggleBiometricAuth.isChecked = vaultModel.password != null || waiting

			//itemView.toggleBiometricAuth.setOnCheckedChangeListener doesn't work because bind can be executed multiple times
			binding.toggleBiometricAuth.setOnClickListener { switch ->
				onVaultBiometricAuthSettingsChanged?.onVaultBiometricAuthSettingsChanged(vaultModel, (switch as CompoundButton).isChecked)
			}
		}

		fun bindUnlockWait(vaultModel: VaultModel): Boolean {
			val waiting = vaultModel.vaultId == waitingVaultId
			binding.cloud.visibility = if (waiting) View.INVISIBLE else View.VISIBLE
			binding.unlockWaitIndicator.visibility = if (waiting) View.VISIBLE else View.GONE
			ViewCompat.setStateDescription(itemView, if (waiting) itemView.context.getString(R.string.unlock_wait_connecting) else null)
			return waiting
		}
	}

	private companion object {

		const val UNLOCK_WAIT_CHANGED = "unlockWaitChanged"
	}
}
