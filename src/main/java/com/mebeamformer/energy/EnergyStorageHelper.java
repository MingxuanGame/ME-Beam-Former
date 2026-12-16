package com.mebeamformer.energy;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

public class EnergyStorageHelper {
    // 只缓存可选模组的接口信息。方块、朝向和可用的能量接口在运行时都可能变化。
    @Nullable
    private static final FluxApi FLUX = FluxApi.load();

    @Nullable
    private static final GTApi GT = GTApi.load();

    private record FluxApi(BlockCapability<?, ?> capability, Method canExtract, Method canReceive,
                           Method extract, Method receive, Method stored) {
        @Nullable
        static FluxApi load() {
            try {
                Class<?> caps = Class.forName("sonar.fluxnetworks.api.FluxCapabilities");
                if (!(caps.getField("BLOCK").get(null) instanceof BlockCapability<?, ?> cap)) return null;

                // 从公共接口解析方法，兼容非公开的实现类和动态代理。
                Class<?> type = cap.typeClass();
                return new FluxApi(cap,
                    type.getMethod("canExtract"),
                    type.getMethod("canReceive"),
                    type.getMethod("extractEnergyL", long.class, boolean.class),
                    type.getMethod("receiveEnergyL", long.class, boolean.class),
                    type.getMethod("getEnergyStoredL"));
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                return null; // 未安装或 API 不兼容，沿用其他能量接口。
            }
        }
    }

    private record GTApi(BlockCapability<?, ?> capability, Method outputsEnergy, Method stored, Method changeEnergy,
                         Method inputsEnergy, Method inputVoltage, Method inputAmperage, Method canInsert, Method accept) {
        @Nullable
        static GTApi load() {
            try {
                if (!(GTEnergyAdapter.getGTCapability() instanceof BlockCapability<?, ?> cap)) return null;

                Class<?> type = cap.typeClass();
                return new GTApi(cap,
                    type.getMethod("outputsEnergy", Direction.class),
                    type.getMethod("getEnergyStored"),
                    type.getMethod("changeEnergy", long.class),
                    type.getMethod("inputsEnergy", Direction.class),
                    type.getMethod("getInputVoltage"),
                    type.getMethod("getInputAmperage"),
                    type.getMethod("getEnergyCanBeInserted"),
                    type.getMethod("acceptEnergyFromNetwork", Direction.class, long.class, long.class));
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                return null;
            }
        }
    }

    @Nullable
    private static <C> Object getStorage(BlockCapability<?, C> capability, Level level, BlockEntity be, @Nullable Direction side) {
        return level.getCapability(capability, be.getBlockPos(), be.getBlockState(), be, capability.contextClass().cast(side));
    }

    public static long extractEnergy(BlockEntity be, @Nullable Direction side, long maxExtract, boolean simulate) {
        if (be == null || be.isRemoved()) return -1;
        Level level = be.getLevel();
        if (level == null) return -1;

        long fluxExtracted = tryExtractFluxEnergy(be, level, side, maxExtract, simulate);
        if (fluxExtracted >= 0) {
            return fluxExtracted;
        }

        long gtExtracted = tryExtractGTEnergy(be, level, side, maxExtract, simulate);
        if (gtExtracted >= 0) {
            return gtExtracted;
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        if (normalCap != null && normalCap.canExtract()) {
            int maxInt = (int) Math.min(maxExtract, Integer.MAX_VALUE);
            return normalCap.extractEnergy(maxInt, simulate);
        }
        
        return -1;
    }
    
    public static long insertEnergy(BlockEntity be, @Nullable Direction side, long maxInsert, boolean simulate) {
        if (be == null || be.isRemoved()) return -1;
        Level level = be.getLevel();
        if (level == null) return -1;

        long fluxInserted = tryInsertFluxEnergy(be, level, side, maxInsert, simulate);
        if (fluxInserted >= 0) {
            return fluxInserted;
        }

        long gtInserted = tryInsertGTEnergy(be, level, side, maxInsert, simulate);
        if (gtInserted >= 0) {
            return gtInserted;
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        if (normalCap != null && normalCap.canReceive()) {
            int maxInt = (int) Math.min(maxInsert, Integer.MAX_VALUE);
            return normalCap.receiveEnergy(maxInt, simulate);
        }
        
        return -1;
    }
    
    public static boolean canExtract(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return false;
        Level level = be.getLevel();
        if (level == null) return false;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null && (boolean) FLUX.canExtract.invoke(storage)) return true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null && normalCap.canExtract();
    }
    
    public static boolean canReceive(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return false;
        Level level = be.getLevel();
        if (level == null) return false;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null && (boolean) FLUX.canReceive.invoke(storage)) return true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null && normalCap.canReceive();
    }
    
    public static long getEnergyStored(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return 0;
        Level level = be.getLevel();
        if (level == null) return 0;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null) return (long) FLUX.stored.invoke(storage);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null ? normalCap.getEnergyStored() : 0;
    }

    private static long tryExtractFluxEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxExtract, boolean simulate) {
        if (FLUX == null) return -1;
        try {
            Object storage = getStorage(FLUX.capability, level, be, side);
            if (storage != null && (boolean) FLUX.canExtract.invoke(storage)) {
                return (long) FLUX.extract.invoke(storage, maxExtract, simulate);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 回退到 GT 或标准 FE。
        }
        return -1;
    }

    private static long tryInsertFluxEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxInsert, boolean simulate) {
        if (FLUX == null) return -1;
        try {
            Object storage = getStorage(FLUX.capability, level, be, side);
            if (storage != null && (boolean) FLUX.canReceive.invoke(storage)) {
                return (long) FLUX.receive.invoke(storage, maxInsert, simulate);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 回退到 GT 或标准 FE。
        }
        return -1;
    }

    private static long tryExtractGTEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxExtractFE, boolean simulate) {
        if (GT == null) return -1;
        try {
            Object container = getStorage(GT.capability, level, be, side);
            if (container == null || !(boolean) GT.outputsEnergy.invoke(container, side)) return -1;

            long storedEU = (long) GT.stored.invoke(container);
            if (storedEU <= 0) return -1;

            long toExtractEU = Math.min(storedEU, GTEnergyAdapter.feToEU(maxExtractFE));
            if (simulate) return GTEnergyAdapter.euToFE(toExtractEU);

            long extractedEU = -(long) GT.changeEnergy.invoke(container, -toExtractEU);
            return GTEnergyAdapter.euToFE(extractedEU);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }

    private static long tryInsertGTEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxInsertFE, boolean simulate) {
        if (GT == null) return -1;
        try {
            Object container = getStorage(GT.capability, level, be, side);
            if (container == null || !(boolean) GT.inputsEnergy.invoke(container, side)) return -1;

            long voltage = (long) GT.inputVoltage.invoke(container);
            long amperage = (long) GT.inputAmperage.invoke(container);
            long canInsertEU = (long) GT.canInsert.invoke(container);
            long toInsertEU = Math.min(canInsertEU, GTEnergyAdapter.feToEU(maxInsertFE));
            toInsertEU = Math.min(toInsertEU, voltage * amperage);
            if (toInsertEU <= 0) return -1;
            if (simulate) return GTEnergyAdapter.euToFE(toInsertEU);

            long actualVoltage = Math.min(voltage, toInsertEU);
            long actualAmperage = Math.min(amperage, toInsertEU / Math.max(actualVoltage, 1));
            long acceptedAmperage = (long) GT.accept.invoke(container, side, actualVoltage, actualAmperage);
            return GTEnergyAdapter.euToFE(actualVoltage * acceptedAmperage);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }
}
