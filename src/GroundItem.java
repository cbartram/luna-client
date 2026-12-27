// Decompiled by Jad v1.5.8f. Copyright 2001 Pavel Kouznetsov.
// Jad home page: http://www.kpdus.com/jad.html
// Decompiler options: packimports(3) 

public class GroundItem extends Entity {

	/**
	 * The virtual button that tells the server this client reads amounts in full. A server sends amounts from 65,535 up
	 * in the larger packets only after it.
	 */
	static final int CLIENT_BUTTON = 20092;

	public int id;
	public int amount;
	/** Whether {@link #amount} came in one of the larger packets, which hold any amount. */
	boolean fullAmount;

	public GroundItem() {
	}

	@Override
	public Model getModel() {
		ItemDefinition def = ItemDefinition.forId(id);
		return def.getModel(amount);
	}
}
