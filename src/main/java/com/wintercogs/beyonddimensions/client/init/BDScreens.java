package com.wintercogs.beyonddimensions.client.init;

import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.client.ui.machine.*;
import com.wintercogs.beyonddimensions.client.ui.network.NetControlScreen;
import com.wintercogs.beyonddimensions.client.ui.network.PrimaryNetScreen;
import com.wintercogs.beyonddimensions.client.ui.storage.InterfaceScreen;
import com.wintercogs.beyonddimensions.client.ui.storage.StorageScreen;
import com.wintercogs.beyonddimensions.common.init.BDMenus;
import com.wintercogs.beyonddimensions.common.menu.*;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import net.minecraft.client.gui.screens.MenuScreens;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;

public class BDScreens
{
    private static final DependentDeferredRegister.MenuScreen SCREENS = DependentDeferredRegister.createMenuScreens(BDConstants.MODID);

    public static void register(IEventBus modBus)
    {
        // 三种存储菜单共用同一个界面
        SCREENS.registerScreen(BDMenus.Dimensions_Net_Menu, StorageScreen::new);
        SCREENS.register(BDMenus.Dimensions_Net_Terminal_Menu, () -> (MenuScreens.ScreenConstructor<DimensionsNetMenu, StorageScreen>) StorageScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Interface_Menu, InterfaceScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Energy_Menu, EnergyScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Pump_Menu, PumpScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Hopper_Menu, HopperScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Furnace_Menu, FurnaceScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Magnet_Menu, MagnetScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Feeder_Menu, FeederScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Restocker_Menu, RestockerScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Stock_Emitter_Menu, StockEmitterScreen::new);
        SCREENS.registerScreen(BDMenus.Xp_Exchange_Menu, XpExchangeScreen::new);
        SCREENS.registerScreen(BDMenus.Net_Control_Menu, NetControlScreen::new);
        SCREENS.registerScreen(BDMenus.Primary_Net_Switcher_Menu, PrimaryNetScreen::new);
        SCREENS.register(modBus);
    }
}
