package fr.timothesandt.pixelyear.ui.map

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.place.Region
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** À la place de la carte sur un téléphone 32 bits, qui n'a pas son code natif. La liste et la recherche de ville restent. */
object NoMapSurface : MapSurface {
    @Composable
    override fun Show(camera: MapCamera, markers: List<Marker>, towns: List<Town>, regions: List<Region>, onTap: (String?) -> Unit, onHold: ((Place) -> Unit)?, modifier: Modifier) {
        Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.map_unsupported), color = PixelYearTheme.colors.text, style = MaterialTheme.typography.bodyMedium)
        }
    }

    fun isNeeded(): Boolean = Build.SUPPORTED_64_BIT_ABIS.isEmpty()
}
