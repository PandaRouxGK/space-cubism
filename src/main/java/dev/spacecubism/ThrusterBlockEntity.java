package dev.spacecubism;

import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.joml.Vector3d;

/**
 * Thruster block entity: consumes fuel and pushes its Sable sub-level along its local +Y through the PROPULSION
 * queued force group, like Sable's propeller does. Already mounted next to a propeller's path, it works in the
 * loaded world (driven by its own BE) and via Sable's block entity actor on a sub-level.
 */
public class ThrusterBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
	public static final double THRUST_ACCEL = 25.0;
	public static final double FUEL_CAPACITY = 12000.0;
	public static final double FUEL_PER_SECOND = 20.0;

	private double fuel = FUEL_CAPACITY;
	private boolean active = false;

	public ThrusterBlockEntity(BlockPos pos, BlockState state) {
		super(SpaceCubismBlocks.THRUSTER_ENTITY, pos, state);
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		out.putDouble("Fuel", this.fuel);
		out.putBoolean("Active", this.active);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		this.fuel = in.getDoubleOr("Fuel", FUEL_CAPACITY);
		this.active = in.getBooleanOr("Active", false);
	}

	public double getFuel() {
		return this.fuel;
	}

	public void setFuel(double fuel) {
		this.fuel = Math.clamp(fuel, 0.0, FUEL_CAPACITY);
		this.setChanged();
	}

	public boolean isActive() {
		return this.active;
	}

	public void setActive(boolean active) {
		this.active = active && this.fuel > 0.0;
		this.setChanged();
	}

	@Override
	public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
		if (!this.active || this.fuel <= 0.0) {
			return;
		}
		double mass = subLevel.getMassTracker().getMass();
		if (mass <= 0.0) {
			return;
		}
		double wanted = FUEL_PER_SECOND * timeStep;
		double burned = Math.min(this.fuel, wanted);
		this.fuel -= burned;
		double throttle = wanted <= 0.0 ? 0.0 : burned / wanted;
		double impulse = mass * THRUST_ACCEL * timeStep * throttle;
		Vector3d point = new Vector3d(this.getBlockPos().getX() + 0.5, this.getBlockPos().getY() + 0.5, this.getBlockPos().getZ() + 0.5);
		Vector3d force = new Vector3d(0.0, impulse, 0.0);
		QueuedForceGroup group = subLevel.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get());
		group.applyAndRecordPointForce(point, force);
		// Sable's ForceTotal only wakes the body when the force changes; keep a resting ship awake while thrusting.
		handle.applyLinearAndAngularImpulse(new Vector3d(), new Vector3d(), true);
		if (this.fuel <= 0.0) {
			this.active = false;
		}
	}
}
