package com.wintercogs.beyonddimensions.common.menu.widget.slot;

import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.common.menu.BDBaseMenu;
import org.jetbrains.annotations.NotNull;


public class OrderedStackTypedSlot extends AbstractStackTypedSlot
{

    public OrderedStackTypedSlot(BDBaseMenu menu, IStackHandler stackTypedHandler, int slotIndex, int xPosition, int yPosition)
    {
        super(menu, stackTypedHandler, slotIndex, xPosition, yPosition);
    }

    public OrderedStackTypedSlot(BDBaseMenu menu, IStackHandler stackTypedHandler, int slotIndex)
    {
        this(menu, stackTypedHandler, slotIndex, 0, 0);
    }

    public OrderedStackTypedSlot(BDBaseMenu menu, IStackHandler stackTypedHandler, int slotIndex, int quickMoveSlotStartIndex, int quickMoveSlotEndIndex, int xPosition, int yPosition)
    {
        super(menu, stackTypedHandler, slotIndex, quickMoveSlotStartIndex, quickMoveSlotEndIndex, xPosition, yPosition);
    }

    @Override
    public boolean isOrdered()
    {
        return true;
    }

    @Override
    public KeyAmount safeInsert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (key != null)
        {
            return storage.insert(theSlot, key, amount, tx);
        }
        return new KeyAmount(ItemStackKey.EMPTY, 0);
    }

    @Override
    public KeyAmount safeExtract(IStackKey<?> key, long amount)
    {
        if (key != null && key.getTypeId().equals(getStack().key().getTypeId()) && key.isSameTypeSameComponents(getStack().key()))
        {
            return Tx.commit(tx -> storage.extract(theSlot, amount, tx));
        }
        return new KeyAmount(EmptyStackKey.INSTANCE, amount);
    }

}
