package db.migration.postgres

import com.luminesway.infinityclinic.medications.seedAllClinics
import org.flywaydb.core.api.migration.BaseJavaMigration
import org.flywaydb.core.api.migration.Context

/** Gives every existing clinic the base medication list; see [seedAllClinics]. */
class V4__seed_medications : BaseJavaMigration() {
    override fun migrate(context: Context) = seedAllClinics(context.connection, System.currentTimeMillis())
}
