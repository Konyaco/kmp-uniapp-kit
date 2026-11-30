export interface SetDataCheckOptions {
  pathLabel?: string;
  forbidDollarKeys?: boolean;
}

export declare function assertSetDataSafe(value: unknown, options?: SetDataCheckOptions): void;
