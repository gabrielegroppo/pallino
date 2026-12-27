package me.pallino.logic.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.pallino.data.account.AccountRepository
import me.pallino.data.account.CloudAccount
import me.pallino.data.account.CloudError

/** How Pallino Cloud is doing now ([CloudLink]): the account, whether the phone is [online], and what the last sync said ([trouble]). */
class ObserveCloudLink(private val account: AccountRepository, private val online: Flow<Boolean>, private val trouble: Flow<CloudError?>) {
    operator fun invoke(): Flow<CloudLink> = combine(account.observeAccount(), online, trouble) { who, network, error ->
        CloudLink.of(signedIn = who !is CloudAccount.SignedOut, ended = who is CloudAccount.Expired, network = network, failed = error != null)
    }.distinctUntilChanged()
}
